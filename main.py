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
    CORSA_10K_WEEK_CONFIG,
    CYCLETTE_Z2_WEEK_CONFIG,
    VOLPE_2_WEEK_CONFIG,
    VOLPE_WEEK_CONFIG,
    WEEK_CONFIG,
    build_coach_workout,
    build_corsa_10k_workout,
    build_cyclette_z2_workout,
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


def _format_pace_min_km(speed_mps: float) -> tuple[int, str]:
    """Converte m/s in (sec_per_km, 'M:SS')."""
    if speed_mps <= 0.0:
        return 0, ""
    sec_per_km = int(round(1000.0 / speed_mps))
    mins, secs = divmod(sec_per_km, 60)
    return sec_per_km, f"{mins}:{secs:02d}"


def _extract_strength_sets(act: dict[str, Any], raw_sets: dict[str, Any] | None) -> list[dict[str, Any]]:
    """
    Estrae serie, ripetizioni, pesi (kg) e volume per ciascun esercizio di forza/cardio.
    Usa prima `exerciseSets` da `get_activity_exercise_sets`, poi fallback su `summarizedExerciseSets`.
    """
    ex_sets = (raw_sets or {}).get("exerciseSets") or []
    grouped: dict[tuple[str, str], dict[str, Any]] = {}
    order: list[tuple[str, str]] = []

    for s in ex_sets:
        if s.get("setType") != "ACTIVE":
            continue
        exercises = s.get("exercises") or []
        cat = str((exercises[0].get("category") if exercises else "") or "").strip()
        name = str((exercises[0].get("name") if exercises else "") or cat).strip()
        if not name and not cat:
            continue
        key = (cat, name)
        if key not in grouped:
            grouped[key] = {
                "exercise": name,
                "category": cat,
                "sets": 0,
                "total_reps": 0,
                "max_weight_kg": 0.0,
                "volume_kg": 0.0,
                "details": [],
            }
            order.append(key)

        entry = grouped[key]
        entry["sets"] += 1
        reps_raw = s.get("repetitionCount")
        reps = int(reps_raw) if reps_raw is not None else 0
        w_raw = s.get("weight")
        w_kg = round(float(w_raw) / 1000.0, 2) if w_raw is not None and float(w_raw) > 0 else 0.0
        dur_raw = s.get("duration")
        dur_sec = int(round(float(dur_raw))) if dur_raw is not None and float(dur_raw) > 0 else 0

        if reps > 0:
            entry["total_reps"] += reps
        if w_kg > entry["max_weight_kg"]:
            entry["max_weight_kg"] = w_kg
        if reps > 0 and w_kg > 0.0:
            entry["volume_kg"] += reps * w_kg

        detail: dict[str, Any] = {}
        if reps > 0:
            detail["reps"] = reps
        if w_kg > 0.0:
            detail["weight_kg"] = w_kg
        if reps == 0 and dur_sec > 0:
            detail["duration_sec"] = dur_sec
        if detail:
            entry["details"].append(detail)

    if order:
        out: list[dict[str, Any]] = []
        for key in order:
            e = grouped[key]
            item: dict[str, Any] = {
                "exercise": e["exercise"],
                "category": e["category"],
                "sets": e["sets"],
            }
            if e["total_reps"] > 0:
                item["total_reps"] = e["total_reps"]
            if e["max_weight_kg"] > 0.0:
                item["max_weight_kg"] = e["max_weight_kg"]
            if e["volume_kg"] > 0.0:
                item["volume_kg"] = round(e["volume_kg"], 1)
            if e["details"]:
                item["details"] = e["details"]
            out.append(item)
        return out

    # Fallback su summarizedExerciseSets (già presente in get_activities)
    summarized = act.get("summarizedExerciseSets") or []
    fallback_out: list[dict[str, Any]] = []
    for s in summarized:
        cat = str(s.get("category") or "").strip()
        sub = str(s.get("subCategory") or cat).strip()
        if not sub and not cat:
            continue
        sets_cnt = int(s.get("sets") or 0)
        reps_cnt = int(s.get("reps") or 0)
        max_w_kg = round(float(s.get("maxWeight") or 0.0) / 1000.0, 2)
        vol_kg = round(float(s.get("volume") or 0.0) / 1000.0, 1)
        dur_ms = float(s.get("duration") or 0.0)

        item = {"exercise": sub, "category": cat, "sets": sets_cnt}
        if reps_cnt > 0:
            item["total_reps"] = reps_cnt
        if max_w_kg > 0.0:
            item["max_weight_kg"] = max_w_kg
        if vol_kg > 0.0:
            item["volume_kg"] = vol_kg
        if reps_cnt == 0 and dur_ms > 0.0:
            item["duration_sec"] = int(round(dur_ms / 1000.0))
        fallback_out.append(item)
    return fallback_out


def _extract_activity_dynamics(act: dict[str, Any], detail_summary: dict[str, Any] | None) -> dict[str, Any]:
    """
    Estrae tutte le dinamiche sport-specifiche disponibili (corsa, ciclismo, nuoto, sci, forza, cardio)
    unendo summary lista attività + summaryDTO di get_activity, omettendo campi nulli o a zero.
    """
    src: dict[str, Any] = {}
    if detail_summary:
        src.update(detail_summary)
    # I campi non nulli del riepilogo lista restano disponibili se mancanti in summaryDTO
    for k, v in act.items():
        if k not in src or src[k] is None:
            src[k] = v

    dyn: dict[str, Any] = {}

    def _put_float(out_key: str, *in_keys: str, scale: float = 1.0, decimals: int = 1) -> None:
        for ik in in_keys:
            val = src.get(ik)
            if val is not None:
                try:
                    fval = float(val) * scale
                    if fval > 0.0:
                        dyn[out_key] = round(fval, decimals)
                        return
                except (TypeError, ValueError):
                    pass

    def _put_int(out_key: str, *in_keys: str) -> None:
        for ik in in_keys:
            val = src.get(ik)
            if val is not None:
                try:
                    ival = int(round(float(val)))
                    if ival > 0:
                        dyn[out_key] = ival
                        return
                except (TypeError, ValueError):
                    pass

    # Comuni
    _put_int("moving_duration_sec", "movingDuration")
    _put_int("elapsed_duration_sec", "elapsedDuration")
    te_label = str(src.get("trainingEffectLabel") or "").strip()
    if te_label and te_label.upper() != "UNKNOWN":
        dyn["training_effect_label"] = te_label
    bb_delta = src.get("differenceBodyBattery")
    if bb_delta is not None:
        try:
            bb_int = int(round(float(bb_delta)))
            if bb_int != 0:
                dyn["body_battery_delta"] = bb_int
        except (TypeError, ValueError):
            pass
    _put_float("vo2_max", "vO2MaxValue", decimals=1)
    _put_float("avg_respiration_brpm", "avgRespirationRate", "averageRespirationRate", decimals=1)
    _put_float("max_respiration_brpm", "maxRespirationRate", decimals=1)
    _put_int("water_loss_ml", "waterEstimated")
    _put_int("steps", "steps")
    _put_int("laps", "lapCount")
    if src.get("minTemperature") is not None:
        try:
            dyn["min_temp_c"] = round(float(src["minTemperature"]), 1)
        except (TypeError, ValueError):
            pass
    if src.get("maxTemperature") is not None:
        try:
            dyn["max_temp_c"] = round(float(src["maxTemperature"]), 1)
        except (TypeError, ValueError):
            pass

    hr_zones: dict[str, float] = {}
    for z in range(1, 6):
        z_sec = src.get(f"hrTimeInZone_{z}")
        if z_sec is not None:
            try:
                z_min = round(float(z_sec) / 60.0, 1)
                if z_min > 0.0:
                    hr_zones[f"z{z}"] = z_min
            except (TypeError, ValueError):
                pass
    if hr_zones:
        dyn["hr_zones_min"] = hr_zones

    # Velocità, passo & dislivello
    _put_float("avg_speed_kmh", "averageSpeed", scale=3.6, decimals=2)
    _put_float("max_speed_kmh", "maxSpeed", scale=3.6, decimals=2)
    _put_float("elevation_gain_m", "elevationGain", decimals=1)
    _put_float("elevation_loss_m", "elevationLoss", decimals=1)
    _put_float("min_elevation_m", "minElevation", decimals=1)
    _put_float("max_elevation_m", "maxElevation", decimals=1)

    sport_type = str((act.get("activityType") or {}).get("typeKey") or "").lower()
    if "run" in sport_type:
        avg_spd = float(src.get("averageSpeed") or 0.0)
        if avg_spd > 0.0:
            pace_sec, pace_str = _format_pace_min_km(avg_spd)
            if pace_sec > 0:
                dyn["avg_pace_sec_per_km"] = pace_sec
                dyn["avg_pace_min_km"] = pace_str
        gap_spd = float(src.get("avgGradeAdjustedSpeed") or 0.0)
        if gap_spd > 0.0:
            _, gap_str = _format_pace_min_km(gap_spd)
            if gap_str:
                dyn["gap_pace_min_km"] = gap_str

    # Dinamiche Corsa & Stamina
    _put_float("avg_cadence_spm", "averageRunningCadenceInStepsPerMinute", "averageRunCadence", decimals=1)
    _put_float("max_cadence_spm", "maxRunningCadenceInStepsPerMinute", "maxRunCadence", decimals=1)
    _put_float("avg_stride_length_cm", "avgStrideLength", "strideLength", decimals=1)
    _put_float("avg_vertical_oscillation_cm", "avgVerticalOscillation", "verticalOscillation", decimals=2)
    _put_float("avg_vertical_ratio_pct", "avgVerticalRatio", "verticalRatio", decimals=2)
    _put_float("avg_ground_contact_time_ms", "avgGroundContactTime", "groundContactTime", decimals=1)
    _put_float("avg_gct_balance_left_pct", "avgGroundContactBalance", "groundContactBalanceLeft", decimals=1)
    _put_float("stamina_start_pct", "beginPotentialStamina", decimals=1)
    _put_float("stamina_end_pct", "endPotentialStamina", decimals=1)
    _put_float("stamina_min_pct", "minAvailableStamina", decimals=1)

    # Potenza (Corsa & Ciclismo)
    _put_int("avg_power_w", "avgPower", "averagePower")
    _put_int("max_power_w", "maxPower")
    _put_int("norm_power_w", "normPower", "normalizedPower")
    _put_float("training_stress_score", "trainingStressScore", decimals=1)
    _put_float("intensity_factor", "intensityFactor", decimals=2)

    pwr_zones: dict[str, float] = {}
    for z in range(1, 6):
        z_sec = src.get(f"powerTimeInZone_{z}")
        if z_sec is not None:
            try:
                z_min = round(float(z_sec) / 60.0, 1)
                if z_min > 0.0:
                    pwr_zones[f"z{z}"] = z_min
            except (TypeError, ValueError):
                pass
    if pwr_zones:
        dyn["power_zones_min"] = pwr_zones

    # Ciclismo
    _put_float("avg_biking_cadence_rpm", "averageBikingCadenceInRevPerMinute", "averageBikeCadence", decimals=1)
    _put_float("max_biking_cadence_rpm", "maxBikingCadenceInRevPerMinute", "maxBikeCadence", decimals=1)
    _put_float("left_right_balance_pct", "avgLeftBalance", "leftRightBalance", decimals=1)

    # Nuoto
    _put_int("avg_swolf", "averageSwolf")
    _put_int("total_strokes", "strokes", "totalNumberOfStrokes")
    _put_float("avg_strokes_per_length", "avgStrokes", "averageStrokes", decimals=1)
    _put_float("pool_length_m", "poolLength", decimals=1)
    _put_int("active_lengths", "activeLengths")
    _put_float("avg_swim_cadence_spm", "averageSwimCadenceInStrokesPerMinute", decimals=1)

    # Sci / Snowboard
    _put_int("total_runs", "totalRuns", "numberOfRuns")
    _put_float("vertical_descent_m", "verticalDescent", "totalDescent", decimals=1)

    # Forza / Palestra
    _put_int("total_sets", "totalSets", "activeSets")
    _put_int("total_reps", "totalReps")

    return dyn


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
                filtered_acts: list[dict[str, Any]] = []
                for act in raw_acts:
                    start_local = str(act.get("startTimeLocal") or "")
                    act_date = start_local[:10] if len(start_local) >= 10 else ""
                    if cutoff_date and act_date and act_date < cutoff_date:
                        continue
                    filtered_acts.append(act)

                def _enrich_activity(act: dict[str, Any]) -> dict[str, Any]:
                    act_id = act.get("activityId") or 0
                    start_local = str(act.get("startTimeLocal") or "")
                    act_date = start_local[:10] if len(start_local) >= 10 else ""
                    sport_type = str((act.get("activityType") or {}).get("typeKey") or "")

                    detail_summary: dict[str, Any] | None = None
                    raw_sets: dict[str, Any] | None = None
                    if act_id:
                        try:
                            detail = client.get_activity(act_id) or {}
                            if isinstance(detail, dict):
                                detail_summary = detail.get("summaryDTO") or detail
                        except Exception as e:
                            logger.warning(f"Dettagli attività {act_id} non disponibili: {e}")

                        is_strength = (
                            sport_type in ("strength_training", "fitness_equipment")
                            or (act.get("totalSets") or 0) > 0
                            or bool(act.get("summarizedExerciseSets"))
                        )
                        if is_strength:
                            try:
                                raw_sets = client.get_activity_exercise_sets(act_id)
                            except Exception as e:
                                logger.warning(f"Exercise sets {act_id} non disponibili: {e}")

                    item: dict[str, Any] = {
                        "activity_id": act_id,
                        "name": act.get("activityName") or "",
                        "sport_type": sport_type,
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
                    }
                    dynamics = _extract_activity_dynamics(act, detail_summary)
                    if dynamics:
                        item["dynamics"] = dynamics
                    strength_sets = _extract_strength_sets(act, raw_sets)
                    if strength_sets:
                        item["strength_sets"] = strength_sets
                    return item

                if filtered_acts:
                    with ThreadPoolExecutor(max_workers=4) as executor:
                        activities_out = list(executor.map(_enrich_activity, filtered_acts))
                else:
                    activities_out = []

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

