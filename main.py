"""
Backend REST API per Vercel Serverless (WSGI / HTTP Request Handler) per Garmin AI Coach (Android).
Compatibile con l'infrastruttura Python Serverless di Vercel.
"""
from __future__ import annotations

import base64
import datetime
import hmac
import json
import logging
import os
import sys
import urllib.parse
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any

import requests

# Configura path per trovare garmin_core
BASE_DIR = Path(__file__).resolve().parent.parent
PROJECT_DIR = Path(__file__).resolve().parent
for _p in (str(PROJECT_DIR), str(BASE_DIR)):
    if _p not in sys.path:
        sys.path.insert(0, _p)

from garmin_core.ai_parser import GarminAIParser
from garmin_core.briefing_data import (
    extract_activities as _bd_extract_activities,
    extract_activity_charts_payload as _bd_extract_activity_charts_payload,
    extract_activity_dynamics as _bd_extract_activity_dynamics,
    extract_garmin_day_wellness as _bd_extract_garmin_day_wellness,
    extract_strength_sets_and_timeline as _bd_extract_strength_sets_and_timeline,
    extract_training_profile as _bd_extract_training_profile,
    extract_wellness_history as _bd_extract_wellness_history,
    format_pace_min_km as _format_pace_min_km,
)
from garmin_core.coach_plan import (
    CORSA_10K_WEEK_CONFIG,
    CYCLETTE_Z2_WEEK_CONFIG,
    VOLPE_2_WEEK_CONFIG,
    VOLPE_WEEK_CONFIG,
    WEEK_CONFIG,
    build_coach_workout,
    build_corsa_10k_workout,
    build_cyclette_z2_workout,
    build_plan_overview_payload,
    build_volpe_2_workout,
    build_volpe_running_workout,
    detect_coach_seduta_from_name,
    garmin_json_to_proposal,
    resolve_plan_schedule_dates,
)
from garmin_core.garmin_client import GarminWorkoutManager
from garmin_core.workout_schema import WorkoutProposal

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("vercel_api")

GOOGLE_OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token"


def _verify_app_sync_secret(environ: dict) -> bool:
    """Verifica l'header opzionale X-App-Secret se APP_SYNC_SECRET è configurato."""
    expected = os.environ.get("APP_SYNC_SECRET", "").strip()
    if not expected:
        return True
    provided = str(environ.get("HTTP_X_APP_SECRET", "") or "").strip()
    return hmac.compare_digest(provided, expected)


def _handle_google_oauth_token_flow(
    environ: dict,
    request_body: bytes,
    start_response: Any,
    grant_type: str,
) -> list[bytes]:
    """Gestisce exchange (authorization_code) e refresh (refresh_token) stateless per Google Drive."""
    json_headers = [("Content-Type", "application/json; charset=utf-8")]
    if not _verify_app_sync_secret(environ):
        start_response("401 Unauthorized", json_headers)
        return [json.dumps({"error": "unauthorized", "error_description": "Invalid X-App-Secret"}).encode("utf-8")]

    try:
        req_data = json.loads(request_body.decode("utf-8")) if request_body else {}
    except Exception:
        start_response("400 Bad Request", json_headers)
        return [json.dumps({"error": "invalid_request", "error_description": "Invalid JSON body"}).encode("utf-8")]

    if grant_type == "authorization_code":
        token_param_key = "code"
        token_param_val = str(req_data.get("server_auth_code") or "").strip()
        missing_msg = "Parametro server_auth_code mancante"
    else:
        token_param_key = "refresh_token"
        token_param_val = str(req_data.get("refresh_token") or "").strip()
        missing_msg = "Parametro refresh_token mancante"

    if not token_param_val:
        start_response("400 Bad Request", json_headers)
        return [json.dumps({"error": "invalid_request", "error_description": missing_msg}).encode("utf-8")]

    client_id = os.environ.get("GOOGLE_CLIENT_ID", "").strip()
    client_secret = os.environ.get("GOOGLE_CLIENT_SECRET", "").strip()
    if not client_id or not client_secret:
        start_response("503 Service Unavailable", json_headers)
        return [json.dumps({
            "error": "oauth_not_configured",
            "error_description": "GOOGLE_CLIENT_ID o GOOGLE_CLIENT_SECRET non configurati su Vercel",
        }).encode("utf-8")]

    try:
        resp = requests.post(
            GOOGLE_OAUTH_TOKEN_URL,
            data={
                token_param_key: token_param_val,
                "client_id": client_id,
                "client_secret": client_secret,
                "grant_type": grant_type,
            },
            timeout=15,
        )
        try:
            resp_json = resp.json()
        except Exception:
            resp_json = {}

        if resp.status_code != 200:
            err_code = resp_json.get("error") or "oauth_error"
            err_desc = resp_json.get("error_description") or resp.text or f"HTTP {resp.status_code}"
            start_response("401 Unauthorized", json_headers)
            return [json.dumps({"error": err_code, "error_description": err_desc}).encode("utf-8")]

        payload: dict[str, Any] = {
            "access_token": resp_json.get("access_token", ""),
            "expires_in": int(resp_json.get("expires_in", 3600) or 3600),
            "token_type": resp_json.get("token_type", "Bearer"),
        }
        if grant_type == "authorization_code":
            payload["refresh_token"] = resp_json.get("refresh_token", "")
            payload["scope"] = resp_json.get("scope", "")

        start_response("200 OK", json_headers)
        return [json.dumps(payload).encode("utf-8")]
    except requests.RequestException as e:
        logger.exception(f"Errore rete verso Google OAuth ({grant_type})")
        start_response("502 Bad Gateway", json_headers)
        return [json.dumps({"error": "upstream_network_error", "error_description": str(e)}).encode("utf-8")]


def _extract_strength_sets(act: dict[str, Any], raw_sets: dict[str, Any] | None) -> list[dict[str, Any]]:
    """Alias retrocompatibile su garmin_core.briefing_data."""
    sets_out, _ = _bd_extract_strength_sets_and_timeline(act, raw_sets)
    return sets_out


def _extract_activity_dynamics(act: dict[str, Any], detail_summary: dict[str, Any] | None) -> dict[str, Any]:
    """Alias retrocompatibile su garmin_core.briefing_data."""
    return _bd_extract_activity_dynamics(act, detail_summary)


def _extract_garmin_day_wellness(client: Any, req_date: str, compact: bool = False) -> dict:
    """Alias retrocompatibile su garmin_core.briefing_data."""
    return _bd_extract_garmin_day_wellness(client, req_date, compact=compact)


def app(environ: dict, start_response: Any) -> list[bytes]:
    """Interfaccia WSGI standard per Vercel Python Serverless (Telegram + REST API per APK)."""
    method = environ.get("REQUEST_METHOD", "GET")
    path = environ.get("PATH_INFO", "")

    # 1. Endpoint REST GET per APK Android
    if method == "GET":
        if path.endswith("/api/workouts"):
            try:
                mgr = GarminWorkoutManager()
                workouts = mgr.list_workouts(limit=15)
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(workouts).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/workouts")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/workout_detail"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                w_id = parsed_qs.get("workout_id", [""])[0]
                if not w_id:
                    start_response("400 Bad Request", [("Content-Type", "application/json")])
                    return [b'{"error": "Parametro workout_id mancante"}']
                mgr = GarminWorkoutManager()
                detail = mgr.get_workout_detail(w_id)
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(detail).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/workout_detail")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/wellness"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                req_date = parsed_qs.get("date", [datetime.date.today().isoformat()])[0]
                days_param = int(parsed_qs.get("days", [1])[0])
                compact = parsed_qs.get("compact", ["0"])[0].lower() in ("1", "true", "yes")

                mgr = GarminWorkoutManager()
                client = mgr.connect()

                if days_param > 1:
                    history_list = _bd_extract_wellness_history(client, req_date, days=days_param, compact=compact)
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(history_list).encode("utf-8")]
                else:
                    wellness_payload = _bd_extract_garmin_day_wellness(
                        client,
                        req_date,
                        compact=compact,
                        include_intraday=(req_date == datetime.date.today().isoformat()),
                    )
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(wellness_payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/wellness")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/training_profile"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                req_date = parsed_qs.get("date", [datetime.date.today().isoformat()])[0]
                mgr = GarminWorkoutManager()
                client = mgr.connect()
                profile = _bd_extract_training_profile(client, ref_date=req_date)
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(profile).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/training_profile")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/activity_charts"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                days_param = int(parsed_qs.get("days", [14])[0])
                limit_param = int(parsed_qs.get("limit", [12])[0])
                max_points = int(parsed_qs.get("max_points", [80])[0])
                intraday_days = int(parsed_qs.get("intraday_days", [3])[0])
                mgr = GarminWorkoutManager()
                client = mgr.connect()
                charts = _bd_extract_activity_charts_payload(
                    client,
                    days=days_param,
                    limit=limit_param,
                    max_points=max_points,
                    intraday_days=intraday_days,
                )
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(charts).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/activity_charts")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/plan_overview"):
            try:
                payload = build_plan_overview_payload()
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/plan_overview")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/activities"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                days_param = int(parsed_qs.get("days", [7])[0])
                limit_param = int(parsed_qs.get("limit", [15])[0])
                include_laps = parsed_qs.get("include_laps", ["1"])[0].lower() in ("1", "true", "yes")

                mgr = GarminWorkoutManager()
                client = mgr.connect()
                activities_out = _bd_extract_activities(
                    client,
                    days=days_param,
                    limit=limit_param,
                    include_laps=include_laps,
                )
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(activities_out).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/activities")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/privacy"):
            html = (
                "<!doctype html><html lang='it'><head><meta charset='utf-8'>"
                "<title>Privacy Policy - Garmin AI Coach</title></head>"
                "<body style='font-family:sans-serif;max-width:720px;margin:40px auto;padding:0 16px;line-height:1.6'>"
                "<h1>Privacy Policy — Garmin AI Coach</h1>"
                "<p>L'applicazione <strong>Garmin AI Coach</strong> (<code>it.franco.garmincoach</code>) è uno strumento ad uso personale.</p>"
                "<ul>"
                "<li><strong>Dati raccolti</strong>: statistiche di recupero (sonno, HRV, frequenza cardiaca a riposo) e allenamenti provenienti dal tuo account Garmin Connect e, se autorizzato dall'utente, in sola lettura da Android Health Connect.</li>"
                "<li><strong>Google Drive (scope <code>drive.file</code>)</strong>: utilizzato esclusivamente per creare e aggiornare il file <code>GarminAICoach/garmin_coach_briefing.json</code> nel tuo Google Drive personale.</li>"
                "<li><strong>Condivisione</strong>: nessun dato viene venduto, ceduto o condiviso con terze parti.</li>"
                "</ul>"
                "<p>Contatto: francesco05.martiri@gmail.com</p></body></html>"
            )
            start_response("200 OK", [("Content-Type", "text/html; charset=utf-8")])
            return [html.encode("utf-8")]

        if path.endswith("/terms"):
            html = (
                "<!doctype html><html lang='it'><head><meta charset='utf-8'>"
                "<title>Termini di Servizio - Garmin AI Coach</title></head>"
                "<body style='font-family:sans-serif;max-width:720px;margin:40px auto;padding:0 16px;line-height:1.6'>"
                "<h1>Termini di Servizio — Garmin AI Coach</h1>"
                "<p><strong>Garmin AI Coach</strong> è un'applicazione personale progettata per sincronizzare i tuoi allenamenti e generare il riepilogo giornaliero su Google Drive.</p>"
                "<p>L'utente mantiene il pieno controllo dei propri token OAuth e può revocare l'accesso in qualsiasi momento dall'app o dalle impostazioni del proprio Account Google.</p>"
                "<p>Contatto: francesco05.martiri@gmail.com</p></body></html>"
            )
            start_response("200 OK", [("Content-Type", "text/html; charset=utf-8")])
            return [html.encode("utf-8")]

        start_response("200 OK", [("Content-Type", "text/plain; charset=utf-8")])
        return [b"Garmin AI Workout Webhook Online (Vercel Serverless)"]

    # 2. Endpoint POST (Telegram Webhook o Caricamento Allenamenti da APK)
    try:
        content_length = int(environ.get("CONTENT_LENGTH", 0) or 0)
    except (ValueError, TypeError):
        content_length = 0

    request_body = environ["wsgi.input"].read(content_length) if content_length > 0 else b"{}"

    if path.endswith("/api/upload_workout"):
        try:
            prop_data = json.loads(request_body.decode("utf-8"))
            proposal = WorkoutProposal.model_validate(prop_data)
            mgr = GarminWorkoutManager()
            res = mgr.upload_proposal(proposal, replace_existing=True)
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(res).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/upload_workout")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/delete_workout"):
        try:
            del_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            w_id = del_data.get("workout_id")
            if not w_id:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                w_id = parsed_qs.get("workout_id", [""])[0]
            if not w_id:
                start_response("400 Bad Request", [("Content-Type", "application/json")])
                return [b'{"error": "Parametro workout_id mancante"}']
            mgr = GarminWorkoutManager()
            mgr.delete_workout(w_id)
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"status": "ok", "deleted_workout_id": w_id}).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/delete_workout")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/schedule_workout"):
        import re as _re
        try:
            sched_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            w_id = sched_data.get("workout_id")
            date_str = str(sched_data.get("date") or "").strip()
            if not w_id or not _re.match(r"^\d{4}-\d{2}-\d{2}$", date_str):
                start_response("400 Bad Request", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps({"error": "Parametri workout_id o date (YYYY-MM-DD) non validi"}).encode("utf-8")]
            datetime.date.fromisoformat(date_str)
            mgr = GarminWorkoutManager()
            mgr.schedule_workout(w_id, date_str)
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"status": "ok", "workout_id": w_id, "date": date_str}).encode("utf-8")]
        except ValueError as e:
            start_response("400 Bad Request", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/schedule_workout")
            start_response("500 Internal Server Error", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/apply_plan_week"):
        try:
            req_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            plan = req_data.get("plan", "PALESTRA").upper()
            week = int(req_data.get("week", 1))
            seduta = req_data.get("seduta", "ALL").upper()
            replace_existing = bool(req_data.get("replace_existing", True))
            schedule_calendar = bool(req_data.get("schedule_calendar", True))
            week_start_date = req_data.get("week_start_date")

            mgr = GarminWorkoutManager()
            uploaded_workouts: list[str] = []
            scheduled_items: list[dict[str, Any]] = []
            schedule_warnings: list[str] = []

            def _upload_and_schedule(
                prop: WorkoutProposal,
                sched_plan: str,
                sched_seduta: str,
                sched_week: int,
            ) -> str:
                res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                w_id = res.get("workoutId")
                w_name = res.get("workoutName", prop.workout_name)
                uploaded_workouts.append(w_name)
                if schedule_calendar and w_id:
                    for iso_date, day_lbl in resolve_plan_schedule_dates(
                        sched_plan,
                        sched_seduta,
                        sched_week,
                        week_start_date=week_start_date,
                    ):
                        try:
                            mgr.schedule_workout(w_id, iso_date)
                            scheduled_items.append(
                                {
                                    "workout_id": w_id,
                                    "workout_name": w_name,
                                    "date": iso_date,
                                    "label": day_lbl,
                                }
                            )
                        except Exception as sched_err:
                            logger.warning(f"Errore pianificazione calendario {w_name} ({iso_date}): {sched_err}")
                            schedule_warnings.append(f"{w_name} ({day_lbl}): {sched_err}")
                return w_name

            if plan in ("CYCLETTE", "CYCLETTE_Z2") or (
                plan in ("PALESTRA", "CORSA_10K") and seduta in ("CYCLETTE", "CYCLETTE_Z2")
            ):
                c_week = max(1, min(13, week))
                cy_info = CYCLETTE_Z2_WEEK_CONFIG.get(c_week, CYCLETTE_Z2_WEEK_CONFIG[1])
                prop = build_cyclette_z2_workout(c_week)
                w_name = _upload_and_schedule(prop, "CYCLETTE_Z2", "CYCLETTE", c_week)
                msg = f"✅ Scheda '{w_name}' ({cy_info['label']}) caricata con successo su Garmin Connect!"
            elif plan == "VOLPE":
                v_info = VOLPE_WEEK_CONFIG.get(week, VOLPE_WEEK_CONFIG[1])
                prop = build_volpe_running_workout(week)
                w_name = _upload_and_schedule(prop, "VOLPE", "VOLPE", week)
                msg = f"✅ Scheda '{w_name}' (W{week}: {v_info['label']}) caricata con successo su Garmin Connect!"
            elif plan == "VOLPE_2":
                v2_week = max(1, min(8, week))
                v2_info = VOLPE_2_WEEK_CONFIG.get(v2_week, VOLPE_2_WEEK_CONFIG[1])
                if seduta == "ALL":
                    for s_code in ("A", "B"):
                        prop = build_volpe_2_workout(s_code, v2_week)
                        _upload_and_schedule(prop, "VOLPE_2", s_code, v2_week)
                    msg = (
                        f"✅ Team Volpe 2 W{v2_week} ({v2_info['label']}) completata: "
                        "Seduta A (Martedì) e Seduta B (Giovedì) caricate su Garmin Connect!"
                    )
                else:
                    s_code = seduta if seduta in ("A", "B") else "A"
                    prop = build_volpe_2_workout(s_code, v2_week)
                    w_name = _upload_and_schedule(prop, "VOLPE_2", s_code, v2_week)
                    msg = f"✅ Team Volpe 2 Seduta {s_code} W{v2_week} ({v2_info['label']}) caricata su Garmin Connect!"
            elif plan == "CORSA_10K":
                c_week = max(1, min(13, week))
                c_info = CORSA_10K_WEEK_CONFIG.get(c_week, CORSA_10K_WEEK_CONFIG[1])
                available = ("MAR", "DOM") if c_info.get("mar") else ("DOM",)
                if seduta == "ALL":
                    for s_code in available:
                        prop = build_corsa_10k_workout(s_code, c_week)
                        _upload_and_schedule(prop, "CORSA_10K", s_code, c_week)
                    if len(available) == 2:
                        msg = f"✅ Corsa 10K W{c_week} ({c_info['label']}) completata: Martedì e Domenica caricate su Garmin Connect!"
                    else:
                        msg = (
                            f"✅ Corsa 10K W{c_week} ({c_info['label']}) caricata: solo Domenica "
                            "(da W2: 1 sola corsa dedicata/sett — Martedì riservato a Team Volpe 2 in W2–W9)."
                        )
                else:
                    s_code = seduta if seduta in available else available[0]
                    prop = build_corsa_10k_workout(s_code, c_week)
                    w_name = _upload_and_schedule(prop, "CORSA_10K", s_code, c_week)
                    msg = f"✅ Corsa 10K ({s_code}) W{c_week} ({c_info['label']}) caricata su Garmin Connect!"
            else:
                # PALESTRA
                w_info = WEEK_CONFIG.get(week, WEEK_CONFIG[1])
                if seduta == "ALL":
                    for s_letter in ("A", "B", "C"):
                        prop = build_coach_workout(s_letter, week)
                        _upload_and_schedule(prop, "PALESTRA", s_letter, week)
                    msg = f"✅ Settimana W{week} ({w_info['label']}) completata: Sedute A, B e C caricate su Garmin Connect!"
                else:
                    prop = build_coach_workout(seduta, week)
                    w_name = _upload_and_schedule(prop, "PALESTRA", seduta, week)
                    msg = f"✅ Seduta {seduta} Settimana W{week} ({w_info['label']}) caricata su Garmin Connect!"

            if scheduled_items:
                labels = ", ".join(item["label"] for item in scheduled_items)
                msg = f"{msg} Calendario Garmin: {labels}."

            resp_payload: dict[str, Any] = {
                "status": "ok",
                "message": msg,
                "workouts": uploaded_workouts,
                "scheduled": scheduled_items,
            }
            if schedule_warnings:
                resp_payload["schedule_warnings"] = schedule_warnings
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/apply_plan_week")
            start_response("500 Internal Server Error", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"status": "error", "message": str(e)}).encode("utf-8")]

    if path.endswith("/api/ai_chat"):
        try:
            chat_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            prompt = chat_data.get("prompt", "")
            image_b64 = chat_data.get("image_base64")
            history = chat_data.get("chat_history", [])

            image_bytes = None
            if image_b64:
                image_bytes = base64.b64decode(image_b64)

            parser = GarminAIParser()
            ctx_lines = []
            for item in (history or []):
                if isinstance(item, dict):
                    r = str(item.get("role") or "").strip()
                    t = str(item.get("text") or "").strip()
                elif isinstance(item, (list, tuple)) and len(item) >= 2:
                    r = str(item[0] or "").strip()
                    t = str(item[1] or "").strip()
                else:
                    continue
                if t:
                    ctx_lines.append(f"{r}: {t}" if r else t)
            if ctx_lines and prompt and ctx_lines[-1].endswith(prompt.strip()):
                ctx_lines.pop()
            ctx = "\n".join(ctx_lines) if ctx_lines else None
            result = parser.analyze_input(
                user_text=prompt if prompt else None,
                image_bytes=image_bytes,
                conversation_context=ctx
            )

            resp_payload = {
                "response": result.assistant_message or "Analisi completata con successo.",
                "status": result.status,
                "proposal": result.workout.model_dump() if result.workout else None
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/ai_chat")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/google_oauth/exchange"):
        return _handle_google_oauth_token_flow(environ, request_body, start_response, "authorization_code")

    if path.endswith("/api/google_oauth/refresh"):
        return _handle_google_oauth_token_flow(environ, request_body, start_response, "refresh_token")

    start_response("404 Not Found", [("Content-Type", "application/json")])
    return [b'{"error": "Endpoint not found"}']


handler = app
Handler = app

