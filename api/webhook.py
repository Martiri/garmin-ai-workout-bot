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
from garmin_core.coach_plan import (
    VOLPE_WEEK_CONFIG,
    WEEK_CONFIG,
    build_coach_workout,
    build_volpe_running_workout,
    detect_coach_seduta_from_name,
    garmin_json_to_proposal,
)
from garmin_core.garmin_client import GarminWorkoutManager
from garmin_core.weight_tracker import (
    apply_weights_to_garmin,
    scan_and_sync_recent_activities,
)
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


def _extract_garmin_day_wellness(client: Any, req_date: str, compact: bool = False) -> dict:
    sleep_score = 0
    sleep_dur = 0
    sleep_start = 0
    sleep_end = 0
    deep_sec = 0
    light_sec = 0
    rem_sec = 0
    awake_sec = 0
    avg_resp = 0.0
    sleep_levels = []
    hr_samples = []

    try:
        sleep_raw = client.get_sleep_data(req_date) or {}
        dto = sleep_raw.get("dailySleepDTO", {}) or {}
        sleep_score = (dto.get("sleepScores") or {}).get("overall", {}).get("value") or 0
        sleep_dur = dto.get("sleepTimeSeconds") or 0
        sleep_start = (dto.get("sleepStartTimestampGMT") or 0) // 1000
        sleep_end = (dto.get("sleepEndTimestampGMT") or 0) // 1000
        deep_sec = dto.get("deepSleepSeconds") or 0
        light_sec = dto.get("lightSleepSeconds") or 0
        rem_sec = dto.get("remSleepSeconds") or 0
        awake_sec = dto.get("awakeSleepSeconds") or 0
        avg_resp = float(dto.get("averageRespirationValue") or 0.0)

        if not compact:
            # Fasi dettagliate (sleepLevels)
            for lvl in sleep_raw.get("sleepLevels", []) or []:
                s_iso = lvl.get("startGMT")
                e_iso = lvl.get("endGMT")
                act = lvl.get("activityLevel")
                stage_str = "light"
                if act == 0.0: stage_str = "deep"
                elif act == 2.0: stage_str = "rem"
                elif act == 3.0: stage_str = "awake"
                if s_iso and e_iso:
                    try:
                        s_dt = datetime.datetime.fromisoformat(s_iso).replace(tzinfo=datetime.timezone.utc)
                        e_dt = datetime.datetime.fromisoformat(e_iso).replace(tzinfo=datetime.timezone.utc)
                        sleep_levels.append({
                            "stage": stage_str,
                            "start_epoch": int(s_dt.timestamp()),
                            "end_epoch": int(e_dt.timestamp())
                        })
                    except Exception:
                        pass

            # Campioni cardiaci notturni (sleepHeartRate)
            for hr in sleep_raw.get("sleepHeartRate", []) or []:
                val = hr.get("value")
                ms = hr.get("startGMT")
                if val and ms:
                    hr_samples.append({
                        "epoch": ms // 1000,
                        "bpm": int(val)
                    })
    except Exception as e_s:
        logger.warning(f"Errore lettura sonno Garmin ({req_date}): {e_s}")

    hrv_val = 0.0
    hrv_status = ""
    try:
        hrv_raw = client.get_hrv_data(req_date) or {}
        hrv_summary = hrv_raw.get("hrvSummary") or {}
        hrv_val = float(hrv_summary.get("lastNightAvg") or 0.0)
        hrv_status = str(hrv_summary.get("status") or "")
    except Exception as e_h:
        logger.warning(f"Errore lettura HRV Garmin ({req_date}): {e_h}")

    steps = 0
    act_kcal = 0.0
    dist_m = 0.0
    rhr = 0
    bb_high = 0
    bb_low = 0
    bb_current = 0
    avg_stress = 0
    max_stress = 0
    min_hr = 0
    max_hr = 0
    mod_min = 0
    vig_min = 0
    try:
        stats = client.get_user_summary(req_date) or {}
        steps = stats.get("totalSteps") or 0
        act_kcal = float(stats.get("activeKilocalories") or 0.0)
        dist_m = float(stats.get("totalDistanceMeters") or 0.0)
        rhr = stats.get("restingHeartRate") or 0
        bb_high = stats.get("bodyBatteryHighestValue") or 0
        bb_low = stats.get("bodyBatteryLowestValue") or 0
        bb_current = stats.get("bodyBatteryMostRecentValue") or 0
        avg_stress = stats.get("averageStressLevel") or 0
        max_stress = stats.get("maxStressLevel") or 0
        min_hr = stats.get("minHeartRate") or 0
        max_hr = stats.get("maxHeartRate") or 0
        mod_min = stats.get("moderateIntensityMinutes") or 0
        vig_min = stats.get("vigorousIntensityMinutes") or 0
    except Exception as e_st:
        logger.warning(f"Errore lettura stats Garmin ({req_date}): {e_st}")

    return {
        "date": req_date,
        "sleep_score": sleep_score,
        "sleep_duration_seconds": sleep_dur,
        "sleep_start_epoch": sleep_start,
        "sleep_end_epoch": sleep_end,
        "deep_sleep_seconds": deep_sec,
        "light_sleep_seconds": light_sec,
        "rem_sleep_seconds": rem_sec,
        "awake_seconds": awake_sec,
        "avg_respiration": avg_resp,
        "hrv_rmssd": hrv_val,
        "hrv_status": hrv_status,
        "resting_hr": rhr,
        "vo2_max": 0.0,
        "steps": steps,
        "active_calories": act_kcal,
        "distance_meters": dist_m,
        "body_battery_high": bb_high,
        "body_battery_low": bb_low,
        "body_battery_current": bb_current,
        "avg_stress": avg_stress,
        "max_stress": max_stress,
        "min_hr": min_hr,
        "max_hr": max_hr,
        "moderate_intensity_min": mod_min,
        "vigorous_intensity_min": vig_min,
        "sleep_levels": sleep_levels,
        "heart_rate_samples": hr_samples,
    }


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
                    base_d = datetime.date.fromisoformat(req_date)
                    dates = [
                        (base_d - datetime.timedelta(days=i)).isoformat()
                        for i in range(min(days_param, 14))
                    ]
                    with ThreadPoolExecutor(max_workers=4) as executor:
                        history_list = list(
                            executor.map(
                                lambda d: _extract_garmin_day_wellness(client, d, compact=compact),
                                dates,
                            )
                        )
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(history_list).encode("utf-8")]
                else:
                    wellness_payload = _extract_garmin_day_wellness(client, req_date, compact=compact)
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(wellness_payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/wellness")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/activities"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                days_param = max(0, min(int(parsed_qs.get("days", [7])[0]), 30))
                limit_param = max(1, min(int(parsed_qs.get("limit", [15])[0]), 30))

                mgr = GarminWorkoutManager()
                client = mgr.connect()
                raw_acts = client.get_activities(0, limit_param) or []

                cutoff_date = (
                    (datetime.date.today() - datetime.timedelta(days=days_param)).isoformat()
                    if days_param > 0
                    else ""
                )
                activities_out: list[dict[str, Any]] = []
                for act in raw_acts:
                    start_local = str(act.get("startTimeLocal") or "")
                    act_date = start_local[:10] if len(start_local) >= 10 else ""
                    if cutoff_date and act_date and act_date < cutoff_date:
                        continue
                    activities_out.append({
                        "activity_id": act.get("activityId") or 0,
                        "name": act.get("activityName") or "",
                        "sport_type": (act.get("activityType") or {}).get("typeKey") or "",
                        "start_local": start_local,
                        "date": act_date,
                        "duration_seconds": int(round(float(act.get("duration") or 0.0))),
                        "distance_meters": float(act.get("distance") or 0.0),
                        "calories": float(act.get("calories") or 0.0),
                        "avg_hr": int(round(float(act.get("averageHR") or 0))),
                        "max_hr": int(round(float(act.get("maxHR") or 0))),
                        "aerobic_te": float(act.get("aerobicTrainingEffect") or 0.0),
                        "anaerobic_te": float(act.get("anaerobicTrainingEffect") or 0.0),
                        "training_load": float(act.get("activityTrainingLoad") or 0.0),
                    })

                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(activities_out).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/activities")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/weights"):
            try:
                from garmin_core.weight_tracker import load_saved_weights, get_exercise_display_name
                saved = load_saved_weights()

                display_list = []
                by_seduta = saved.get("by_seduta", {})
                for sed_key in ("A", "B", "C"):
                    sed_info = by_seduta.get(sed_key, {})
                    w_dict = sed_info.get("weights", {})
                    s_date = sed_info.get("date", "")
                    for k, kg in w_dict.items():
                        cat = k.split(":")[0] if ":" in k else ""
                        if kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
                            continue
                        name = get_exercise_display_name(k)
                        display_list.append({
                            "exercise": name,
                            "weight_kg": float(kg),
                            "seduta": sed_key,
                            "date": s_date
                        })

                if not display_list and saved.get("by_exercise"):
                    for k, kg in saved["by_exercise"].items():
                        cat = k.split(":")[0] if ":" in k else ""
                        if kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
                            continue
                        name = get_exercise_display_name(k)
                        display_list.append({
                            "exercise": name,
                            "weight_kg": float(kg),
                            "seduta": None,
                            "date": ""
                        })

                payload = {
                    "last_synced_at": saved.get("last_synced_at"),
                    "by_seduta": by_seduta,
                    "display_list": display_list
                }
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/weights")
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
        except Exception as e:
            logger.exception("Errore POST /api/delete_workout")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/apply_plan_week"):
        try:
            req_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            plan = req_data.get("plan", "PALESTRA").upper()
            week = int(req_data.get("week", 1))
            seduta = req_data.get("seduta", "ALL").upper()
            replace_existing = bool(req_data.get("replace_existing", True))

            mgr = GarminWorkoutManager()
            uploaded_workouts: list[str] = []

            if plan == "VOLPE":
                v_info = VOLPE_WEEK_CONFIG.get(week, VOLPE_WEEK_CONFIG[1])
                prop = build_volpe_running_workout(week)
                res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                w_name = res.get("workoutName", prop.workout_name)
                uploaded_workouts.append(w_name)
                msg = f"✅ Scheda '{w_name}' (W{week}: {v_info['label']}) caricata con successo su Garmin Connect!"
            else:
                # PALESTRA
                from garmin_core.weight_tracker import load_saved_weights
                saved = load_saved_weights()
                w_map = {k: v.get("weight_kg", 0.0) for k, v in saved.get("exercises", {}).items() if isinstance(v, dict)}

                w_info = WEEK_CONFIG.get(week, WEEK_CONFIG[1])
                if seduta == "ALL":
                    for s_letter in ("A", "B", "C"):
                        prop = build_coach_workout(s_letter, week, weights_map=w_map)
                        res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                        uploaded_workouts.append(res.get("workoutName", prop.workout_name))
                    msg = f"✅ Settimana W{week} ({w_info['label']}) completata: Sedute A, B e C caricate su Garmin Connect!"
                else:
                    prop = build_coach_workout(seduta, week, weights_map=w_map)
                    res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                    w_name = res.get("workoutName", prop.workout_name)
                    uploaded_workouts.append(w_name)
                    msg = f"✅ Seduta {seduta} Settimana W{week} ({w_info['label']}) caricata su Garmin Connect!"

            resp_payload = {
                "status": "ok",
                "message": msg,
                "workouts": uploaded_workouts,
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/apply_plan_week")
            start_response("500 Internal Server Error", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"status": "error", "message": str(e)}).encode("utf-8")]

    if path.endswith("/api/sync_weights"):
        try:
            from garmin_core.weight_tracker import (
                scan_and_sync_recent_activities,
                load_saved_weights,
                get_exercise_display_name,
            )
            mgr = GarminWorkoutManager()
            results = scan_and_sync_recent_activities(mgr, max_activities=15, notify_telegram=False)
            saved = load_saved_weights()

            display_list = []
            by_seduta = saved.get("by_seduta", {})
            for sed_key in ("A", "B", "C"):
                sed_info = by_seduta.get(sed_key, {})
                w_dict = sed_info.get("weights", {})
                s_date = sed_info.get("date", "")
                for k, kg in w_dict.items():
                    cat = k.split(":")[0] if ":" in k else ""
                    if kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
                        continue
                    name = get_exercise_display_name(k)
                    display_list.append({
                        "exercise": name,
                        "weight_kg": float(kg),
                        "seduta": sed_key,
                        "date": s_date
                    })

            new_count = len(results)
            msg = (
                f"✅ Scansione completata: rilevati carichi per {new_count} allenamenti recenti!"
                if new_count > 0
                else "ℹ️ Nessuna nuova attività registrata. Carichi già aggiornati."
            )

            resp_payload = {
                "status": "ok",
                "message": msg,
                "new_activities_count": new_count,
                "display_list": display_list,
                "last_synced_at": saved.get("last_synced_at")
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/sync_weights")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"status": "error", "message": str(e)}).encode("utf-8")]

    if path.endswith("/api/apply_weights"):
        try:
            from garmin_core.weight_tracker import apply_weights_to_garmin
            req_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            seduta = req_data.get("seduta", "ALL").upper()
            week = int(req_data.get("week", 0))

            mgr = GarminWorkoutManager()
            applied_names = []

            if seduta == "ALL":
                for s_letter in ("A", "B", "C"):
                    res = apply_weights_to_garmin(mgr, seduta=s_letter, week=(week if week > 0 else None))
                    applied_names.append(res.get("workout_name", f"Seduta {s_letter}"))
            else:
                res = apply_weights_to_garmin(mgr, seduta=seduta, week=(week if week > 0 else None))
                applied_names.append(res.get("workout_name", f"Seduta {seduta}"))

            resp_payload = {
                "status": "ok",
                "message": f"🎉 Carichi applicati su Garmin Connect per: {', '.join(applied_names)}!",
                "workouts": applied_names
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/apply_weights")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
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
            ctx = "\n".join([f"{role}: {text}" for role, text in history]) if history else None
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

