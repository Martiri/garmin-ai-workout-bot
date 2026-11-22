"""
Backend REST API per Vercel Serverless (WSGI / HTTP Request Handler) per Garmin AI Coach (Android).
Compatibile con l'infrastruttura Python Serverless di Vercel.
"""
from __future__ import annotations

import base64
import json
import logging
import os
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any

# Configura path per trovare garmin_core
BASE_DIR = Path(__file__).resolve().parent.parent
if str(BASE_DIR) not in sys.path:
    sys.path.insert(0, str(BASE_DIR))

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

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("vercel_api")


def _extract_garmin_day_wellness(client: Any, req_date: str) -> dict:
    import datetime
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
        sleep_raw = client.get_sleep_data(req_date)
        dto = sleep_raw.get("dailySleepDTO", {})
        sleep_score = dto.get("sleepScores", {}).get("overall", {}).get("value") or 0
        sleep_dur = dto.get("sleepTimeSeconds") or 0
        sleep_start = (dto.get("sleepStartTimestampGMT") or 0) // 1000
        sleep_end = (dto.get("sleepEndTimestampGMT") or 0) // 1000
        deep_sec = dto.get("deepSleepSeconds") or 0
        light_sec = dto.get("lightSleepSeconds") or 0
        rem_sec = dto.get("remSleepSeconds") or 0
        awake_sec = dto.get("awakeSleepSeconds") or 0
        avg_resp = float(dto.get("averageRespirationValue") or 0.0)

        # Fasi dettagliate (sleepLevels)
        for lvl in sleep_raw.get("sleepLevels", []):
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
        for hr in sleep_raw.get("sleepHeartRate", []):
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
    try:
        hrv_raw = client.get_hrv_data(req_date)
        hrv_val = float(hrv_raw.get("hrvSummary", {}).get("lastNightAvg") or 0.0)
    except Exception as e_h:
        logger.warning(f"Errore lettura HRV Garmin ({req_date}): {e_h}")

    steps = 0
    act_kcal = 0.0
    dist_m = 0.0
    rhr = 0
    try:
        stats = client.get_user_summary(req_date)
        steps = stats.get("totalSteps") or 0
        act_kcal = float(stats.get("activeKilocalories") or 0.0)
        dist_m = float(stats.get("totalDistanceMeters") or 0.0)
        rhr = stats.get("restingHeartRate") or 0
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
        "resting_hr": rhr,
        "vo2_max": 0.0,
        "steps": steps,
        "active_calories": act_kcal,
        "distance_meters": dist_m,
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
                import datetime
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                req_date = parsed_qs.get("date", [datetime.date.today().isoformat()])[0]
                days_param = int(parsed_qs.get("days", [1])[0])

                mgr = GarminWorkoutManager()
                client = mgr.connect()

                if days_param > 1:
                    base_d = datetime.date.fromisoformat(req_date)
                    history_list = []
                    for i in range(min(days_param, 14)):
                        cur_d_str = (base_d - datetime.timedelta(days=i)).isoformat()
                        day_res = _extract_garmin_day_wellness(client, cur_d_str)
                        history_list.append(day_res)
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(history_list).encode("utf-8")]
                else:
                    wellness_payload = _extract_garmin_day_wellness(client, req_date)
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(wellness_payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/wellness")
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

    start_response("404 Not Found", [("Content-Type", "application/json")])
    return [b'{"error": "Endpoint not found"}']


handler = app
Handler = app

