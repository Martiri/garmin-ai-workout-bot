"""
Modulo condiviso per l'estrazione completa, compatta e fault-tolerant dei dati
Garmin Connect destinati al briefing giornaliero Google Drive (`garmin_coach_briefing.json`),
ai grafici completi (`garmin_activity_charts.json`) e alla CLI locale (Antigravity).
"""
from __future__ import annotations

import datetime
import logging
from concurrent.futures import ThreadPoolExecutor
from typing import Any, Optional

logger = logging.getLogger("briefing_data")

_WORKOUT_FEEL_LABELS = {
    0: "VERY_WEAK",
    25: "WEAK",
    50: "NORMAL",
    75: "STRONG",
    100: "VERY_STRONG",
}

_PR_KEEP_KEYS = {
    "pr.label.1k.run": "1k_run",
    "pr.label.1mile.run": "1mi_run",
    "pr.label.5k.run": "5k_run",
    "pr.label.10k.run": "10k_run",
    "pr.label.half.marathon": "half_marathon",
    "pr.label.full.marathon": "marathon",
    "pr.label.farthest.run": "longest_run",
    "pr.label.farthest.cycle": "longest_cycle",
    "pr.label.40k.cycle": "40k_cycle",
    "pr.label.max.elev": "max_elevation_cycle",
    "pr.label.max.power": "max_power_cycle",
}

_CHART_CHANNELS: list[tuple[str, list[str], int]] = [
    ("t_s", ["sumDuration"], 0),
    ("dist_m", ["sumDistance"], 0),
    ("hr", ["directHeartRate"], 0),
    ("spd", ["directSpeed"], 2),
    ("gap", ["directGradeAdjustedSpeed"], 2),
    ("cad", ["directDoubleCadence", "directRunCadence", "directBikeCadence"], 0),
    ("pwr", ["directPower"], 0),
    ("elev", ["directElevation"], 1),
    ("vspd", ["directVerticalSpeed"], 2),
    ("gct", ["directGroundContactTime"], 0),
    ("vo", ["directVerticalOscillation"], 1),
    ("vr", ["directVerticalRatio"], 1),
    ("stride", ["directStrideLength"], 0),
    ("stamina", ["directAvailableStamina"], 0),
    ("perf", ["directPerformanceCondition"], 0),
    ("resp", ["directRespirationRate"], 0),
    ("bb", ["directBodyBattery"], 0),
    ("temp", ["directAirTemperature"], 1),
]

CHART_CHANNELS_LEGEND: dict[str, str] = {
    "t_s": "elapsed active duration (s)",
    "dist_m": "cumulative distance (m)",
    "hr": "heart rate (bpm)",
    "spd": "speed (m/s)",
    "gap": "grade adjusted speed (m/s)",
    "cad": "cadence (spm or rpm)",
    "pwr": "power (W)",
    "elev": "elevation (m)",
    "vspd": "vertical speed (m/s)",
    "gct": "ground contact time (ms)",
    "vo": "vertical oscillation (cm)",
    "vr": "vertical ratio (%)",
    "stride": "stride length (cm)",
    "stamina": "available stamina (%)",
    "perf": "performance condition delta",
    "resp": "respiration rate (brpm)",
    "bb": "body battery (%)",
    "temp": "air/device temperature (C)",
}


def _safe_float(val: Any, default: float = 0.0) -> float:
    if val is None or isinstance(val, bool):
        return default
    if isinstance(val, (int, float)):
        return float(val)
    if isinstance(val, str):
        try:
            return float(val)
        except ValueError:
            return default
    return default


def _safe_opt_float(val: Any) -> Optional[float]:
    if val is None or isinstance(val, bool):
        return None
    if isinstance(val, (int, float)):
        return float(val)
    if isinstance(val, str):
        try:
            return float(val)
        except ValueError:
            return None
    return None


def _safe_int(val: Any, default: int = 0) -> int:
    fval = _safe_opt_float(val)
    if fval is None:
        return default
    return int(round(fval))


def _safe_str(val: Any, default: str = "") -> str:
    if val is None:
        return default
    if isinstance(val, str):
        return val.strip()
    return default


def _as_dict(val: Any) -> dict[str, Any]:
    return val if isinstance(val, dict) else {}


def _as_list(val: Any) -> list[Any]:
    return val if isinstance(val, list) else []


def format_pace_min_km(speed_mps: float) -> tuple[int, str]:
    """Converte m/s in (sec_per_km, 'M:SS')."""
    if speed_mps <= 0.0:
        return 0, ""
    sec_per_km = int(round(1000.0 / speed_mps))
    mins, secs = divmod(sec_per_km, 60)
    return sec_per_km, f"{mins}:{secs:02d}"


def format_duration_hms(seconds: float) -> str:
    """Formatta secondi in 'MM:SS' o 'H:MM:SS'."""
    total = int(round(seconds))
    if total <= 0:
        return ""
    hrs, rem = divmod(total, 3600)
    mins, secs = divmod(rem, 60)
    if hrs > 0:
        return f"{hrs}:{mins:02d}:{secs:02d}"
    return f"{mins}:{secs:02d}"


def lt_speed_to_mps(raw_val: float) -> float:
    """
    Converte la velocità soglia anaerobica Garmin in m/s.
    Garmin espone `lactateThresholdSpeed` in decimetri/s (~0.3083 -> 3.083 m/s -> 5:24/km).
    """
    if raw_val <= 0.0:
        return 0.0
    if raw_val < 1.0:
        return raw_val * 10.0
    return raw_val


def _f_to_c(temp_f: float) -> float:
    return round((temp_f - 32.0) * 5.0 / 9.0, 1)


def _mph_to_kmh(mph: float) -> float:
    return round(mph * 1.60934, 1)


def _map_workout_feel(raw_feel: int) -> str:
    if raw_feel in _WORKOUT_FEEL_LABELS:
        return _WORKOUT_FEEL_LABELS[raw_feel]
    nearest = min(_WORKOUT_FEEL_LABELS.keys(), key=lambda k: abs(k - raw_feel))
    return _WORKOUT_FEEL_LABELS[nearest]


def _pick_primary_device_entry(device_map: dict[str, Any]) -> dict[str, Any]:
    if not isinstance(device_map, dict):
        return {}
    first_dict: dict[str, Any] = {}
    for entry in device_map.values():
        if isinstance(entry, dict):
            if not first_dict:
                first_dict = entry
            if entry.get("primaryTrainingDevice") is True:
                return entry
    return first_dict


def _extract_hr_zone_list(raw_zones: Any) -> tuple[dict[str, float], dict[str, int]]:
    """Estrae (minuti_in_zona, limiti_inferiori_bpm) da get_activity_hr_in_timezones."""
    mins: dict[str, float] = {}
    bounds: dict[str, int] = {}
    for z in _as_list(raw_zones):
        if not isinstance(z, dict):
            continue
        z_num = _safe_int(z.get("zoneNumber"))
        if not (1 <= z_num <= 5):
            continue
        secs = _safe_float(z.get("secsInZone"))
        if secs > 0.0:
            z_min = round(secs / 60.0, 1)
            if z_min > 0.0:
                mins[f"z{z_num}"] = z_min
        low = _safe_int(z.get("zoneLowBoundary"))
        if low > 0:
            bounds[f"z{z_num}"] = low
    return mins, bounds


def _extract_power_zone_list(raw_zones: Any) -> tuple[dict[str, float], dict[str, int]]:
    """Estrae (minuti_in_zona, limiti_inferiori_watt) da get_activity_power_in_timezones."""
    mins: dict[str, float] = {}
    bounds: dict[str, int] = {}
    for z in _as_list(raw_zones):
        if not isinstance(z, dict):
            continue
        z_num = _safe_int(z.get("zoneNumber"))
        if not (1 <= z_num <= 5):
            continue
        secs = _safe_float(z.get("secsInZone"))
        if secs > 0.0:
            z_min = round(secs / 60.0, 1)
            if z_min > 0.0:
                mins[f"z{z_num}"] = z_min
        low = _safe_int(z.get("zoneLowBoundary"))
        if low > 0:
            bounds[f"z{z_num}"] = low
    return mins, bounds


def _format_weather(weather_raw: Any) -> dict[str, Any]:
    w = _as_dict(weather_raw)
    temp_f = _safe_opt_float(w.get("temp"))
    if temp_f is None:
        return {}
    out: dict[str, Any] = {"temp_c": _f_to_c(temp_f)}
    app_f = _safe_opt_float(w.get("apparentTemp"))
    if app_f is not None:
        out["apparent_temp_c"] = _f_to_c(app_f)
    dew_f = _safe_opt_float(w.get("dewPoint"))
    if dew_f is not None:
        out["dew_point_c"] = _f_to_c(dew_f)
    hum = _safe_opt_float(w.get("relativeHumidity"))
    if hum is not None:
        out["humidity_pct"] = int(round(hum))
    wind_mph = _safe_opt_float(w.get("windSpeed"))
    if wind_mph is not None:
        out["wind_kmh"] = _mph_to_kmh(wind_mph)
    wind_dir = _safe_str(w.get("windDirectionCompassPoint")).upper()
    if wind_dir:
        out["wind_dir"] = wind_dir
    wt_desc = _safe_str(_as_dict(w.get("weatherTypeDTO")).get("desc"))
    if wt_desc and wt_desc.lower() != "unknown":
        out["condition"] = wt_desc
    return out


def _format_gear_names(gear_raw: Any) -> list[str]:
    names: list[str] = []
    for g in _as_list(gear_raw):
        if not isinstance(g, dict):
            continue
        brand = _safe_str(g.get("brand"))
        model = _safe_str(g.get("model"))
        display = f"{brand} {model}".strip() or _safe_str(g.get("displayName")) or _safe_str(g.get("customMakeModel"))
        if not display:
            continue
        dist_m = _safe_float(g.get("distanceUsedMeters"))
        if dist_m > 0.0:
            names.append(f"{display} ({round(dist_m / 1000.0, 1)} km)")
        else:
            names.append(display)
    return names


def extract_garmin_day_wellness(
    client: Any,
    req_date: str,
    compact: bool = False,
    hydration_by_date: Optional[dict[str, dict[str, Any]]] = None,
    include_intraday: bool = False,
) -> dict[str, Any]:
    """
    Estrae i dati giornalieri di sonno, HRV, passi/piani, stress breakdown,
    Body Battery e idratazione preservando tutte le chiavi legacy.
    """
    sleep_score = 0
    sleep_dur = 0
    sleep_start = 0
    sleep_end = 0
    deep_sec = 0
    light_sec = 0
    rem_sec = 0
    awake_sec = 0
    avg_resp = 0.0
    min_resp = 0.0
    max_resp = 0.0
    sleep_score_feedback = ""
    sleep_score_insight = ""
    sleep_need_min = 0
    sleep_need_baseline_min = 0
    sleep_need_feedback = ""
    next_sleep_need_min = 0
    awake_count = 0
    restless_moments = 0
    avg_sleep_stress = 0.0
    avg_sleep_hr = 0
    sleep_bb_change = 0
    nap_min = 0
    sleep_levels: list[dict[str, Any]] = []
    hr_samples: list[dict[str, Any]] = []

    try:
        sleep_raw = _as_dict(client.get_sleep_data(req_date))
        dto = _as_dict(sleep_raw.get("dailySleepDTO"))
        scores = _as_dict(dto.get("sleepScores"))
        sleep_score = _safe_int(_as_dict(scores.get("overall")).get("value"))
        sleep_dur = _safe_int(dto.get("sleepTimeSeconds"))
        sleep_start = _safe_int(dto.get("sleepStartTimestampGMT")) // 1000
        sleep_end = _safe_int(dto.get("sleepEndTimestampGMT")) // 1000
        deep_sec = _safe_int(dto.get("deepSleepSeconds"))
        light_sec = _safe_int(dto.get("lightSleepSeconds"))
        rem_sec = _safe_int(dto.get("remSleepSeconds"))
        awake_sec = _safe_int(dto.get("awakeSleepSeconds"))
        avg_resp = _safe_float(dto.get("averageRespirationValue"))
        min_resp = _safe_float(dto.get("lowestRespirationValue"))
        max_resp = _safe_float(dto.get("highestRespirationValue"))
        sleep_score_feedback = _safe_str(dto.get("sleepScoreFeedback"))
        insight_p = _safe_str(dto.get("sleepScorePersonalizedInsight"))
        insight_g = _safe_str(dto.get("sleepScoreInsight"))
        sleep_score_insight = insight_p if insight_p and insight_p != "NONE" else (insight_g if insight_g != "NONE" else "")
        sleep_need = _as_dict(dto.get("sleepNeed"))
        sleep_need_min = _safe_int(sleep_need.get("actual"))
        sleep_need_baseline_min = _safe_int(sleep_need.get("baseline"))
        fb_parts = [p for p in (_safe_str(sleep_need.get("feedback")), _safe_str(sleep_need.get("trainingFeedback"))) if p and p != "NO_CHANGE"]
        sleep_need_feedback = " | ".join(fb_parts)
        next_sleep_need = _as_dict(dto.get("nextSleepNeed"))
        next_sleep_need_min = _safe_int(next_sleep_need.get("actual"))
        awake_count = _safe_int(dto.get("awakeCount"))
        restless_moments = _safe_int(sleep_raw.get("restlessMomentsCount"))
        avg_sleep_stress = round(_safe_float(dto.get("avgSleepStress")), 1)
        avg_sleep_hr = _safe_int(dto.get("avgHeartRate"))
        sleep_bb_change = _safe_int(sleep_raw.get("bodyBatteryChange"))
        nap_min = _safe_int(dto.get("napTimeSeconds")) // 60

        if not compact:
            for lvl in _as_list(sleep_raw.get("sleepLevels")):
                if not isinstance(lvl, dict):
                    continue
                s_iso = lvl.get("startGMT")
                e_iso = lvl.get("endGMT")
                act = lvl.get("activityLevel")
                stage_str = "light"
                if act == 0.0:
                    stage_str = "deep"
                elif act == 2.0:
                    stage_str = "rem"
                elif act == 3.0:
                    stage_str = "awake"
                if isinstance(s_iso, str) and isinstance(e_iso, str):
                    try:
                        s_dt = datetime.datetime.fromisoformat(s_iso).replace(tzinfo=datetime.timezone.utc)
                        e_dt = datetime.datetime.fromisoformat(e_iso).replace(tzinfo=datetime.timezone.utc)
                        sleep_levels.append({
                            "stage": stage_str,
                            "start_epoch": int(s_dt.timestamp()),
                            "end_epoch": int(e_dt.timestamp()),
                        })
                    except Exception:
                        pass

            for hr in _as_list(sleep_raw.get("sleepHeartRate")):
                if not isinstance(hr, dict):
                    continue
                val = _safe_int(hr.get("value"))
                ms = _safe_int(hr.get("startGMT"))
                if val > 0 and ms > 0:
                    hr_samples.append({
                        "epoch": ms // 1000,
                        "bpm": val,
                    })
    except Exception as e_s:
        logger.warning(f"Errore lettura sonno Garmin ({req_date}): {e_s}")

    hrv_val = 0.0
    hrv_status = ""
    hrv_weekly_avg = 0.0
    hrv_5min_high = 0
    hrv_baseline_low = 0
    hrv_baseline_upper = 0
    hrv_low_upper = 0
    hrv_feedback = ""
    try:
        hrv_raw = _as_dict(client.get_hrv_data(req_date))
        hrv_summary = _as_dict(hrv_raw.get("hrvSummary"))
        hrv_val = _safe_float(hrv_summary.get("lastNightAvg"))
        hrv_status = _safe_str(hrv_summary.get("status"))
        hrv_weekly_avg = _safe_float(hrv_summary.get("weeklyAvg"))
        hrv_5min_high = _safe_int(hrv_summary.get("lastNight5MinHigh"))
        baseline = _as_dict(hrv_summary.get("baseline"))
        hrv_baseline_low = _safe_int(baseline.get("balancedLow"))
        hrv_baseline_upper = _safe_int(baseline.get("balancedUpper"))
        hrv_low_upper = _safe_int(baseline.get("lowUpper"))
        hrv_feedback = _safe_str(hrv_summary.get("feedbackPhrase"))
    except Exception as e_h:
        logger.warning(f"Errore lettura HRV Garmin ({req_date}): {e_h}")

    steps = 0
    step_goal = 0
    act_kcal = 0.0
    dist_m = 0.0
    floors_asc = 0.0
    floors_desc = 0.0
    floors_goal = 0
    active_min = 0
    highly_active_min = 0
    sedentary_min = 0
    rhr = 0
    bb_high = 0
    bb_low = 0
    bb_current = 0
    bb_at_wake = 0
    bb_charged = 0
    bb_drained = 0
    bb_sleep_gain = 0
    bb_feedback = ""
    avg_stress = 0
    max_stress = 0
    stress_qualifier = ""
    stress_rest_min = 0
    stress_low_min = 0
    stress_medium_min = 0
    stress_high_min = 0
    stress_activity_min = 0
    stress_pct = 0.0
    min_hr = 0
    max_hr = 0
    mod_min = 0
    vig_min = 0
    try:
        stats = _as_dict(client.get_user_summary(req_date))
        steps = _safe_int(stats.get("totalSteps"))
        step_goal = _safe_int(stats.get("dailyStepGoal"))
        act_kcal = _safe_float(stats.get("activeKilocalories"))
        dist_m = _safe_float(stats.get("totalDistanceMeters"))
        floors_asc = round(_safe_float(stats.get("floorsAscended")), 1)
        floors_desc = round(_safe_float(stats.get("floorsDescended")), 1)
        floors_goal = _safe_int(stats.get("userFloorsAscendedGoal"))
        active_min = _safe_int(stats.get("activeSeconds")) // 60
        highly_active_min = _safe_int(stats.get("highlyActiveSeconds")) // 60
        sedentary_min = _safe_int(stats.get("sedentarySeconds")) // 60
        rhr = _safe_int(stats.get("restingHeartRate"))
        bb_high = _safe_int(stats.get("bodyBatteryHighestValue"))
        bb_low = _safe_int(stats.get("bodyBatteryLowestValue"))
        bb_current = _safe_int(stats.get("bodyBatteryMostRecentValue"))
        bb_at_wake = _safe_int(stats.get("bodyBatteryAtWakeTime"))
        bb_charged = _safe_int(stats.get("bodyBatteryChargedValue"))
        bb_drained = _safe_int(stats.get("bodyBatteryDrainedValue"))
        bb_sleep_gain = _safe_int(stats.get("bodyBatteryDuringSleep"))
        bb_feedback = _safe_str(_as_dict(stats.get("bodyBatteryDynamicFeedbackEvent")).get("feedbackShortType"))
        avg_stress = _safe_int(stats.get("averageStressLevel"))
        max_stress = _safe_int(stats.get("maxStressLevel"))
        stress_qualifier = _safe_str(stats.get("stressQualifier"))
        stress_rest_min = _safe_int(stats.get("restStressDuration")) // 60
        stress_low_min = _safe_int(stats.get("lowStressDuration")) // 60
        stress_medium_min = _safe_int(stats.get("mediumStressDuration")) // 60
        stress_high_min = _safe_int(stats.get("highStressDuration")) // 60
        stress_activity_min = _safe_int(stats.get("activityStressDuration")) // 60
        stress_pct = round(_safe_float(stats.get("stressPercentage")), 1)
        min_hr = _safe_int(stats.get("minHeartRate"))
        max_hr = _safe_int(stats.get("maxHeartRate"))
        mod_min = _safe_int(stats.get("moderateIntensityMinutes"))
        vig_min = _safe_int(stats.get("vigorousIntensityMinutes"))
    except Exception as e_st:
        logger.warning(f"Errore lettura stats Garmin ({req_date}): {e_st}")

    hydration_ml = 0
    hydration_goal_ml = 0
    sweat_loss_ml = 0
    hydration_activity_ml = 0
    if hydration_by_date and req_date in hydration_by_date:
        h_entry = _as_dict(hydration_by_date.get(req_date))
        hydration_ml = _safe_int(h_entry.get("valueInML"))
        hydration_goal_ml = _safe_int(h_entry.get("goalInML"))

    if include_intraday or (hydration_by_date is None and req_date == datetime.date.today().isoformat()):
        try:
            h_raw = _as_dict(client.get_hydration_data(req_date))
            h_val = _safe_int(h_raw.get("valueInML"))
            h_goal = _safe_int(h_raw.get("goalInML"))
            if h_val > 0:
                hydration_ml = h_val
            if h_goal > 0:
                hydration_goal_ml = h_goal
            sweat_loss_ml = _safe_int(h_raw.get("sweatLossInML"))
            hydration_activity_ml = _safe_int(h_raw.get("activityIntakeInML"))
        except Exception as e_hy:
            logger.debug(f"Idratazione giornaliera non disponibile ({req_date}): {e_hy}")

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
        "min_respiration": min_resp,
        "max_respiration": max_resp,
        "sleep_score_feedback": sleep_score_feedback,
        "sleep_score_insight": sleep_score_insight,
        "sleep_need_min": sleep_need_min,
        "sleep_need_baseline_min": sleep_need_baseline_min,
        "sleep_need_feedback": sleep_need_feedback,
        "next_sleep_need_min": next_sleep_need_min,
        "awake_count": awake_count,
        "restless_moments": restless_moments,
        "avg_sleep_stress": avg_sleep_stress,
        "avg_sleep_hr": avg_sleep_hr,
        "sleep_bb_change": sleep_bb_change,
        "nap_min": nap_min,
        "hrv_rmssd": hrv_val,
        "hrv_status": hrv_status,
        "hrv_weekly_avg": hrv_weekly_avg,
        "hrv_5min_high": hrv_5min_high,
        "hrv_baseline_low": hrv_baseline_low,
        "hrv_baseline_upper": hrv_baseline_upper,
        "hrv_low_upper": hrv_low_upper,
        "hrv_feedback": hrv_feedback,
        "resting_hr": rhr,
        "vo2_max": 0.0,
        "steps": steps,
        "step_goal": step_goal,
        "active_calories": act_kcal,
        "distance_meters": dist_m,
        "floors_ascended": floors_asc,
        "floors_descended": floors_desc,
        "floors_goal": floors_goal,
        "active_min": active_min,
        "highly_active_min": highly_active_min,
        "sedentary_min": sedentary_min,
        "body_battery_high": bb_high,
        "body_battery_low": bb_low,
        "body_battery_current": bb_current,
        "body_battery_at_wake": bb_at_wake,
        "body_battery_charged": bb_charged,
        "body_battery_drained": bb_drained,
        "body_battery_sleep_gain": bb_sleep_gain,
        "body_battery_feedback": bb_feedback,
        "avg_stress": avg_stress,
        "max_stress": max_stress,
        "stress_qualifier": stress_qualifier,
        "stress_rest_min": stress_rest_min,
        "stress_low_min": stress_low_min,
        "stress_medium_min": stress_medium_min,
        "stress_high_min": stress_high_min,
        "stress_activity_min": stress_activity_min,
        "stress_pct": stress_pct,
        "hydration_ml": hydration_ml,
        "hydration_goal_ml": hydration_goal_ml,
        "sweat_loss_ml": sweat_loss_ml,
        "hydration_activity_ml": hydration_activity_ml,
        "min_hr": min_hr,
        "max_hr": max_hr,
        "moderate_intensity_min": mod_min,
        "vigorous_intensity_min": vig_min,
        "sleep_levels": sleep_levels,
        "heart_rate_samples": hr_samples,
    }


def extract_wellness_history(
    client: Any,
    base_date: str,
    days: int = 7,
    compact: bool = True,
) -> list[dict[str, Any]]:
    """Scarica lo storico wellness degli ultimi `days` giorni (max 14) con idratazione batch."""
    base_d = datetime.date.fromisoformat(base_date)
    count = max(1, min(days, 14))
    dates = [(base_d - datetime.timedelta(days=i)).isoformat() for i in range(count)]

    hydration_by_date: dict[str, dict[str, Any]] = {}
    try:
        raw_hyd = _as_list(client.get_daily_hydration_stats(dates[-1], dates[0]))
        for entry in raw_hyd:
            if isinstance(entry, dict):
                cdate = _safe_str(entry.get("calendarDate"))
                if cdate:
                    hydration_by_date[cdate] = entry
    except Exception as e_hb:
        logger.debug(f"Storico idratazione batch non disponibile: {e_hb}")

    with ThreadPoolExecutor(max_workers=4) as executor:
        return list(
            executor.map(
                lambda d: extract_garmin_day_wellness(
                    client,
                    d,
                    compact=compact,
                    hydration_by_date=hydration_by_date,
                    include_intraday=(d == dates[0]),
                ),
                dates,
            )
        )


def _format_readiness_snapshot(snap: dict[str, Any]) -> dict[str, Any]:
    if not snap:
        return {}
    rec_min = _safe_int(snap.get("recoveryTime"))
    out: dict[str, Any] = {
        "date": _safe_str(snap.get("calendarDate")),
        "timestamp_local": _safe_str(snap.get("timestampLocal")),
        "score": _safe_int(snap.get("score")),
        "level": _safe_str(snap.get("level")),
    }
    fb = _safe_str(snap.get("feedbackShort"))
    if fb:
        out["feedback_short"] = fb
    if rec_min > 0:
        out["recovery_time_hours"] = round(rec_min / 60.0, 1)
    acute = _safe_int(snap.get("acuteLoad"))
    if acute > 0:
        out["acute_load"] = acute
    sleep_score = _safe_int(snap.get("sleepScore"))
    if sleep_score > 0:
        out["sleep_score"] = sleep_score
    sleep_fb = _safe_str(snap.get("sleepScoreFactorFeedback"))
    if sleep_fb:
        out["sleep_feedback"] = sleep_fb
    hrv_status = _safe_str(snap.get("hrvFactorFeedback"))
    if hrv_status:
        out["hrv_status"] = hrv_status
    hrv_weekly_avg = _safe_int(snap.get("hrvWeeklyAverage"))
    if hrv_weekly_avg > 0:
        out["hrv_weekly_avg"] = hrv_weekly_avg
    for out_k, in_k in (
        ("sleep_score_pct", "sleepScoreFactorPercent"),
        ("recovery_time_pct", "recoveryTimeFactorPercent"),
        ("hrv_pct", "hrvFactorPercent"),
        ("acwr_pct", "acwrFactorPercent"),
        ("stress_pct", "stressHistoryFactorPercent"),
        ("sleep_history_pct", "sleepHistoryFactorPercent"),
    ):
        val = _safe_int(snap.get(in_k))
        if val > 0:
            out[out_k] = val
    return out


def extract_training_profile(client: Any, ref_date: Optional[str] = None) -> dict[str, Any]:
    """
    Estrae il profilo fisiologico e di carico completo dell'atleta:
    VO2 Max (+90gg), Soglia Anaerobica LT (+180gg), Zone FC/Potenza e Max HR,
    Training Status + Acute/Chronic/ACWR (+28gg), Load Focus 4 sett.,
    Training Readiness + Recovery Time (+7gg), Race Predictions (+90gg),
    Endurance/Hill Score, Fitness Age, Acclimatazione, Personal Records,
    Peso/Composizione, Gear/Scarpe, Calendario Garmin (±7gg) e dispositivo.
    """
    today_d = datetime.date.fromisoformat(ref_date) if ref_date else datetime.date.today()
    today = today_d.isoformat()
    d7 = (today_d - datetime.timedelta(days=6)).isoformat()
    d28 = (today_d - datetime.timedelta(days=28)).isoformat()
    d30 = (today_d - datetime.timedelta(days=30)).isoformat()
    d90 = (today_d - datetime.timedelta(days=90)).isoformat()
    d180 = (today_d - datetime.timedelta(days=180)).isoformat()
    next7 = (today_d + datetime.timedelta(days=7)).isoformat()

    def _fetch(name: str, fn: Any) -> Any:
        try:
            return fn()
        except Exception as e:
            logger.debug(f"training_profile.{name} non disponibile: {e}")
            return None

    tasks: dict[str, Any] = {
        "training_status": lambda: client.get_training_status(today),
        "max_metrics_90d": lambda: client.get_max_metrics_range(d90, today),
        "lt_latest": lambda: client.get_lactate_threshold(latest=True),
        "lt_180d": lambda: client.get_lactate_threshold(latest=False, start_date=d180, end_date=today),
        "weekly_status_28d": lambda: client.get_weekly_training_status(d28, today),
        "readiness_7d": lambda: client.get_training_readiness_range(d7, today),
        "readiness_morning": lambda: client.get_morning_training_readiness(today),
        "hr_zones": lambda: client.get_heart_rate_zones(),
        "power_zones": lambda: client.get_power_zones(),
        "race_pred_latest": lambda: client.get_race_predictions(),
        "race_pred_90d": lambda: client.get_race_predictions(startdate=d90, enddate=today, _type="daily"),
        "endurance": lambda: client.get_endurance_score(d30, today),
        "hill": lambda: client.get_hill_score(d30, today),
        "fitness_age": lambda: client.get_fitness_age_details(today),
        "pr_list": lambda: client.get_personal_record(),
        "pr_types": lambda: client.get_personal_record_types(),
        "weight_latest": lambda: client.get_latest_weight(today),
        "body_comp_30d": lambda: client.get_body_composition(d30, today),
        "gear": lambda: client.get_gear_list(),
        "calendar": lambda: client.get_scheduled_workouts_by_period(d7, next7),
        "devices": lambda: client.get_devices(),
    }

    with ThreadPoolExecutor(max_workers=6) as executor:
        futures = {k: executor.submit(_fetch, k, fn) for k, fn in tasks.items()}
        raw = {k: fut.result() for k, fut in futures.items()}

    profile: dict[str, Any] = {"as_of_date": today}

    # Dispositivo primario
    devices = _as_list(raw.get("devices"))
    if devices:
        first_dev = _as_dict(devices[0])
        dev_name = _safe_str(first_dev.get("productDisplayName")) or _safe_str(first_dev.get("deviceName"))
        if dev_name:
            profile["device"] = dev_name

    # VO2 Max + Training Status + Load Focus + Acclimatazione
    ts = _as_dict(raw.get("training_status"))
    vo2_root = _as_dict(ts.get("mostRecentVO2Max"))
    vo2_gen = _as_dict(vo2_root.get("generic"))
    vo2_cyc = _as_dict(vo2_root.get("cycling"))
    vo2_out: dict[str, Any] = {}
    if _safe_float(vo2_gen.get("vo2MaxPreciseValue")) > 0 or _safe_float(vo2_gen.get("vo2MaxValue")) > 0:
        vo2_out["running_precise"] = round(_safe_float(vo2_gen.get("vo2MaxPreciseValue") or vo2_gen.get("vo2MaxValue")), 1)
        vo2_out["running"] = _safe_int(vo2_gen.get("vo2MaxValue") or vo2_gen.get("vo2MaxPreciseValue"))
        vo2_out["date"] = _safe_str(vo2_gen.get("calendarDate"))
    if _safe_float(vo2_cyc.get("vo2MaxPreciseValue")) > 0 or _safe_float(vo2_cyc.get("vo2MaxValue")) > 0:
        vo2_out["cycling_precise"] = round(_safe_float(vo2_cyc.get("vo2MaxPreciseValue") or vo2_cyc.get("vo2MaxValue")), 1)

    vo2_hist: list[dict[str, Any]] = []
    for entry in _as_list(raw.get("max_metrics_90d")):
        if not isinstance(entry, dict):
            continue
        gen = _as_dict(entry.get("generic"))
        cdate = _safe_str(gen.get("calendarDate"))
        val = _safe_float(gen.get("vo2MaxPreciseValue") or gen.get("vo2MaxValue"))
        if cdate and val > 0:
            pt = {"date": cdate, "vo2": round(val, 1)}
            sport = _safe_str(gen.get("sport"))
            if sport:
                pt["sport"] = sport
            if not vo2_hist or vo2_hist[-1]["date"] != cdate:
                vo2_hist.append(pt)
    if vo2_hist:
        vo2_out["history_90d"] = vo2_hist[-20:]
    if vo2_out:
        profile["vo2_max"] = vo2_out

    # Training Status & Acute/Chronic Load
    latest_ts_root = _as_dict(ts.get("mostRecentTrainingStatus"))
    ts_entry = _pick_primary_device_entry(_as_dict(latest_ts_root.get("latestTrainingStatusData")))
    if ts_entry:
        t_status: dict[str, Any] = {
            "date": _safe_str(ts_entry.get("calendarDate")),
            "status_code": _safe_int(ts_entry.get("trainingStatus")),
            "phrase": _safe_str(ts_entry.get("trainingStatusFeedbackPhrase")),
            "fitness_trend": _safe_int(ts_entry.get("fitnessTrend")),
            "training_paused": bool(ts_entry.get("trainingPaused", False)),
        }
        since = _safe_str(ts_entry.get("sinceDate"))
        if since:
            t_status["since_date"] = since
        acute_dto = _as_dict(ts_entry.get("acuteTrainingLoadDTO"))
        if acute_dto:
            t_status["acute_load"] = _safe_int(acute_dto.get("dailyTrainingLoadAcute"))
            t_status["chronic_load"] = _safe_int(acute_dto.get("dailyTrainingLoadChronic"))
            t_status["optimal_min"] = round(_safe_float(acute_dto.get("minTrainingLoadChronic")), 1)
            t_status["optimal_max"] = round(_safe_float(acute_dto.get("maxTrainingLoadChronic")), 1)
            t_status["acwr"] = round(_safe_float(acute_dto.get("dailyAcuteChronicWorkloadRatio")), 2)
            t_status["acwr_status"] = _safe_str(acute_dto.get("acwrStatus"))
            t_status["acwr_pct"] = _safe_int(acute_dto.get("acwrPercent"))
            fb_acwr = _safe_str(acute_dto.get("acwrStatusFeedback"))
            if fb_acwr:
                t_status["acwr_feedback"] = fb_acwr
        profile["training_status"] = t_status

    # Load Focus 4 settimane
    lb_root = _as_dict(ts.get("mostRecentTrainingLoadBalance"))
    lb_entry = _pick_primary_device_entry(_as_dict(lb_root.get("metricsTrainingLoadBalanceDTOMap")))
    if lb_entry:
        profile["load_focus_4w"] = {
            "date": _safe_str(lb_entry.get("calendarDate")),
            "aerobic_low": round(_safe_float(lb_entry.get("monthlyLoadAerobicLow")), 1),
            "aerobic_low_target": [
                _safe_int(lb_entry.get("monthlyLoadAerobicLowTargetMin")),
                _safe_int(lb_entry.get("monthlyLoadAerobicLowTargetMax")),
            ],
            "aerobic_high": round(_safe_float(lb_entry.get("monthlyLoadAerobicHigh")), 1),
            "aerobic_high_target": [
                _safe_int(lb_entry.get("monthlyLoadAerobicHighTargetMin")),
                _safe_int(lb_entry.get("monthlyLoadAerobicHighTargetMax")),
            ],
            "anaerobic": round(_safe_float(lb_entry.get("monthlyLoadAnaerobic")), 1),
            "anaerobic_target": [
                _safe_int(lb_entry.get("monthlyLoadAnaerobicTargetMin")),
                _safe_int(lb_entry.get("monthlyLoadAnaerobicTargetMax")),
            ],
            "feedback": _safe_str(lb_entry.get("trainingBalanceFeedbackPhrase")),
        }

    # Acclimatazione quota/caldo
    accl = _as_dict(vo2_root.get("heatAltitudeAcclimation")) or _as_dict(ts.get("heatAltitudeAcclimationDTO"))
    if accl:
        profile["acclimation"] = {
            "altitude_m": _safe_int(accl.get("altitudeAcclimation")),
            "altitude_trend": _safe_str(accl.get("altitudeTrend")),
            "current_altitude_m": _safe_int(accl.get("currentAltitude")),
            "heat_pct": _safe_int(accl.get("heatAcclimationPercentage")),
            "heat_trend": _safe_str(accl.get("heatTrend")),
        }

    # Storico 28gg Training Status & ACWR
    w_ts = _as_dict(raw.get("weekly_status_28d"))
    report_data = _as_dict(w_ts.get("reportData"))
    dev_items: list[Any] = []
    for lst in report_data.values():
        if isinstance(lst, list) and lst:
            dev_items = lst
            break
    load_hist_28d: list[dict[str, Any]] = []
    for item in dev_items:
        if not isinstance(item, dict):
            continue
        cdate = _safe_str(item.get("calendarDate"))
        if not cdate:
            continue
        acute = _as_dict(item.get("acuteTrainingLoadDTO"))
        row: dict[str, Any] = {
            "date": cdate,
            "status": _safe_str(item.get("trainingStatusFeedbackPhrase")),
        }
        if acute:
            row["acute"] = _safe_int(acute.get("dailyTrainingLoadAcute"))
            row["chronic"] = _safe_int(acute.get("dailyTrainingLoadChronic"))
            row["min_opt"] = round(_safe_float(acute.get("minTrainingLoadChronic")), 1)
            row["max_opt"] = round(_safe_float(acute.get("maxTrainingLoadChronic")), 1)
            row["acwr"] = round(_safe_float(acute.get("dailyAcuteChronicWorkloadRatio")), 2)
            row["acwr_status"] = _safe_str(acute.get("acwrStatus"))
        load_hist_28d.append(row)
    if load_hist_28d:
        profile["training_load_history_28d"] = load_hist_28d[-28:]

    # Soglia Anaerobica (Lactate Threshold) + storico 180gg
    lt_latest = _as_dict(raw.get("lt_latest"))
    lt_sh = _as_dict(lt_latest.get("speed_and_heart_rate"))
    lt_pw = _as_dict(lt_latest.get("power"))
    lt_out: dict[str, Any] = {}
    if lt_sh or lt_pw:
        lt_hr = _safe_int(lt_sh.get("heartRate"))
        lt_hr_cyc = _safe_int(lt_sh.get("heartRateCycling"))
        lt_spd_raw = _safe_float(lt_sh.get("speed"))
        lt_spd_mps = lt_speed_to_mps(lt_spd_raw)
        if lt_hr > 0:
            lt_out["hr_bpm"] = lt_hr
        if lt_hr_cyc > 0:
            lt_out["hr_cycling_bpm"] = lt_hr_cyc
        if lt_spd_mps > 0.0:
            lt_out["speed_mps"] = round(lt_spd_mps, 3)
            _, lt_pace = format_pace_min_km(lt_spd_mps)
            if lt_pace:
                lt_out["pace_min_km"] = lt_pace
        lt_date = _safe_str(lt_sh.get("calendarDate"))[:10]
        if lt_date:
            lt_out["updated_date"] = lt_date
        ftp_w = _safe_int(lt_pw.get("functionalThresholdPower"))
        if ftp_w > 0:
            lt_out["power_w"] = ftp_w
        p2w = _safe_float(lt_pw.get("powerToWeight"))
        if p2w > 0.0:
            lt_out["power_to_weight"] = round(p2w, 2)
        lt_w_kg = _safe_float(lt_pw.get("weight"))
        if lt_w_kg > 0.0:
            lt_out["weight_kg"] = round(lt_w_kg, 1)

    lt_180 = _as_dict(raw.get("lt_180d"))
    lt_hist: dict[str, list[dict[str, Any]]] = {}
    for key_name, mapper in (
        ("speed", lambda v: format_pace_min_km(lt_speed_to_mps(v))[1]),
        ("heart_rate", lambda v: int(round(v))),
        ("power", lambda v: int(round(v))),
    ):
        series: list[dict[str, Any]] = []
        last_val: Any = None
        for pt in _as_list(lt_180.get(key_name)):
            if not isinstance(pt, dict):
                continue
            d_from = _safe_str(pt.get("from"))
            v_num = _safe_opt_float(pt.get("value"))
            if not d_from or v_num is None or v_num <= 0:
                continue
            mapped = mapper(v_num)
            if not mapped:
                continue
            if mapped != last_val:
                series.append({"date": d_from, "value": mapped})
                last_val = mapped
        if series:
            out_key = "pace_min_km" if key_name == "speed" else ("hr_bpm" if key_name == "heart_rate" else "power_w")
            lt_hist[out_key] = series[-15:]
    if lt_hist:
        lt_out["history_180d"] = lt_hist
    if lt_out:
        profile["lactate_threshold"] = lt_out

    # Training Readiness (attuale, mattutino e 7gg)
    r_list = [x for x in _as_list(raw.get("readiness_7d")) if isinstance(x, dict)]
    r_morn = _as_dict(raw.get("readiness_morning"))
    if r_list or r_morn:
        r_list_sorted = sorted(r_list, key=lambda x: _safe_str(x.get("timestampLocal")))
        tr_out: dict[str, Any] = {}
        today_snaps = [x for x in r_list_sorted if _safe_str(x.get("calendarDate")) == today]
        if today_snaps:
            tr_out["current"] = _format_readiness_snapshot(today_snaps[-1])
        elif r_list_sorted:
            tr_out["current"] = _format_readiness_snapshot(r_list_sorted[-1])
        if r_morn:
            tr_out["morning"] = _format_readiness_snapshot(r_morn)

        by_day: dict[str, list[dict[str, Any]]] = {}
        for x in r_list_sorted:
            d = _safe_str(x.get("calendarDate"))
            if d:
                by_day.setdefault(d, []).append(x)
        daily_7d: list[dict[str, Any]] = []
        for d in sorted(by_day.keys(), reverse=True):
            snaps = by_day[d]
            first_s = snaps[0]
            last_s = snaps[-1]
            rec_h = round(_safe_int(last_s.get("recoveryTime")) / 60.0, 1)
            row_r: dict[str, Any] = {
                "date": d,
                "morning_score": _safe_int(first_s.get("score")),
                "latest_score": _safe_int(last_s.get("score")),
                "level": _safe_str(last_s.get("level")),
                "recovery_time_hours": rec_h,
            }
            ac = _safe_int(last_s.get("acuteLoad"))
            if ac > 0:
                row_r["acute_load"] = ac
            daily_7d.append(row_r)
        if daily_7d:
            tr_out["daily_7d"] = daily_7d
        profile["training_readiness"] = tr_out

    # Zone FC & Max HR per sport
    hr_zones_out: dict[str, dict[str, Any]] = {}
    for z in _as_list(raw.get("hr_zones")):
        if not isinstance(z, dict):
            continue
        sport = _safe_str(z.get("sport")).upper()
        if not sport:
            continue
        hr_zones_out[sport] = {
            "method": _safe_str(z.get("trainingMethod")),
            "max_hr": _safe_int(z.get("maxHeartRateUsed")),
            "resting_hr": _safe_int(z.get("restingHeartRateUsed")),
            "lthr": _safe_int(z.get("lactateThresholdHeartRateUsed")),
            "z1_floor": _safe_int(z.get("zone1Floor")),
            "z2_floor": _safe_int(z.get("zone2Floor")),
            "z3_floor": _safe_int(z.get("zone3Floor")),
            "z4_floor": _safe_int(z.get("zone4Floor")),
            "z5_floor": _safe_int(z.get("zone5Floor")),
        }
    if hr_zones_out:
        profile["hr_zones_by_sport"] = hr_zones_out

    # Zone Potenza per sport
    pwr_zones_out: dict[str, dict[str, Any]] = {}
    for z in _as_list(raw.get("power_zones")):
        if not isinstance(z, dict):
            continue
        sport = _safe_str(z.get("sport")).upper()
        if not sport:
            continue
        ftp_z = _safe_int(z.get("functionalThresholdPower"))
        if ftp_z <= 0:
            continue
        pwr_zones_out[sport] = {
            "ftp_w": ftp_z,
            "z1_floor": _safe_int(z.get("zone1Floor")),
            "z2_floor": _safe_int(z.get("zone2Floor")),
            "z3_floor": _safe_int(z.get("zone3Floor")),
            "z4_floor": _safe_int(z.get("zone4Floor")),
            "z5_floor": _safe_int(z.get("zone5Floor")),
        }
    if pwr_zones_out:
        profile["power_zones_by_sport"] = pwr_zones_out

    # Race Predictions + delta 30/90gg
    rp = _as_dict(raw.get("race_pred_latest"))
    if rp and _safe_int(rp.get("time10K")) > 0:
        t5 = _safe_int(rp.get("time5K"))
        t10 = _safe_int(rp.get("time10K"))
        thm = _safe_int(rp.get("timeHalfMarathon"))
        tm = _safe_int(rp.get("timeMarathon"))
        rp_out: dict[str, Any] = {
            "date": _safe_str(rp.get("calendarDate")),
            "5k": format_duration_hms(t5),
            "5k_sec": t5,
            "10k": format_duration_hms(t10),
            "10k_sec": t10,
            "half_marathon": format_duration_hms(thm),
            "half_marathon_sec": thm,
            "marathon": format_duration_hms(tm),
            "marathon_sec": tm,
        }
        rp_hist = [x for x in _as_list(raw.get("race_pred_90d")) if isinstance(x, dict)]
        if rp_hist:
            rp_hist_sorted = sorted(rp_hist, key=lambda x: _safe_str(x.get("calendarDate")))
            oldest = rp_hist_sorted[0]
            old_10k = _safe_int(oldest.get("time10K"))
            if old_10k > 0:
                rp_out["10k_90d_ago"] = format_duration_hms(old_10k)
                rp_out["delta_90d_10k_sec"] = t10 - old_10k
            target_30d = d30
            snap_30 = next((x for x in rp_hist_sorted if _safe_str(x.get("calendarDate")) >= target_30d), None)
            if snap_30:
                s30_10k = _safe_int(snap_30.get("time10K"))
                if s30_10k > 0:
                    rp_out["10k_30d_ago"] = format_duration_hms(s30_10k)
                    rp_out["delta_30d_10k_sec"] = t10 - s30_10k
        profile["race_predictions"] = rp_out

    # Endurance Score
    es = _as_dict(raw.get("endurance"))
    if _safe_int(es.get("avg")) > 0 or _safe_int(es.get("max")) > 0:
        es_out: dict[str, Any] = {
            "avg_30d": _safe_int(es.get("avg")),
            "max_30d": _safe_int(es.get("max")),
        }
        dto_es = _as_dict(es.get("enduranceScoreDTO"))
        if _safe_int(dto_es.get("overallScore")) > 0:
            es_out["current"] = _safe_int(dto_es.get("overallScore"))
        profile["endurance_score"] = es_out

    # Hill Score
    hs = _as_dict(raw.get("hill"))
    hs_list = [x for x in _as_list(hs.get("hillScoreDTOList")) if isinstance(x, dict)]
    if hs_list or _safe_int(hs.get("maxScore")) > 0:
        hs_out: dict[str, Any] = {"max_30d": _safe_int(hs.get("maxScore"))}
        if hs_list:
            hs_latest = sorted(hs_list, key=lambda x: _safe_str(x.get("calendarDate")))[-1]
            hs_out["overall"] = _safe_int(hs_latest.get("overallScore"))
            hs_out["strength"] = _safe_int(hs_latest.get("strengthScore"))
            hs_out["endurance"] = _safe_int(hs_latest.get("enduranceScore"))
            trend = _safe_str(hs_latest.get("trend"))
            if trend:
                hs_out["trend"] = trend
        profile["hill_score"] = hs_out

    # Fitness Age
    fa = _as_dict(raw.get("fitness_age"))
    if _safe_float(fa.get("fitnessAge")) > 0:
        fa_out: dict[str, Any] = {
            "chronological_age": _safe_int(fa.get("chronologicalAge")),
            "fitness_age": round(_safe_float(fa.get("fitnessAge")), 1),
            "achievable_age": round(_safe_float(fa.get("achievableFitnessAge")), 1),
        }
        bmi_val = _safe_float(_as_dict(_as_dict(fa.get("components")).get("bmi")).get("value"))
        if bmi_val > 0:
            fa_out["bmi"] = round(bmi_val, 1)
        profile["fitness_age"] = fa_out

    # Personal Records
    pr_type_map: dict[int, str] = {}
    for pt in _as_list(raw.get("pr_types")):
        if isinstance(pt, dict):
            tid = _safe_int(pt.get("id"))
            key = _safe_str(pt.get("key"))
            if tid and key:
                pr_type_map[tid] = key
    prs_out: list[dict[str, Any]] = []
    for pr in _as_list(raw.get("pr_list")):
        if not isinstance(pr, dict):
            continue
        tid = _safe_int(pr.get("typeId"))
        raw_key = pr_type_map.get(tid, "")
        label = _PR_KEEP_KEYS.get(raw_key)
        if not label:
            continue
        val = _safe_float(pr.get("value"))
        if val <= 0:
            continue
        if label in ("1k_run", "1mi_run", "5k_run", "10k_run", "half_marathon", "marathon", "40k_cycle"):
            formatted = format_duration_hms(val)
        elif label in ("longest_run", "longest_cycle"):
            formatted = f"{round(val / 1000.0, 2)} km"
        elif label == "max_elevation_cycle":
            formatted = f"{int(round(val))} m"
        else:
            formatted = str(round(val, 1))
        prs_out.append({
            "record": label,
            "sport": _safe_str(pr.get("activityType")),
            "value": formatted,
            "date": _safe_str(pr.get("activityStartDateTimeLocalFormatted"))[:10],
            "activity": _safe_str(pr.get("activityName")),
        })
    if prs_out:
        profile["personal_records"] = prs_out

    # Peso & composizione corporea
    wl = _as_dict(raw.get("weight_latest"))
    bc = _as_dict(raw.get("body_comp_30d"))
    w_grams = _safe_float(wl.get("weight"))
    if w_grams <= 0:
        dw_list = [x for x in _as_list(bc.get("dateWeightList")) if isinstance(x, dict)]
        if dw_list:
            w_grams = _safe_float(dw_list[-1].get("weight"))
    if w_grams > 0:
        bc_out: dict[str, Any] = {"weight_kg": round(w_grams / 1000.0, 1)}
        w_date_ms = _safe_int(wl.get("timestampGMT") or wl.get("date"))
        if w_date_ms > 0:
            bc_out["date"] = datetime.datetime.fromtimestamp(w_date_ms / 1000.0, tz=datetime.timezone.utc).date().isoformat()
        for out_k, in_k, scale in (
            ("bmi", "bmi", 1.0),
            ("body_fat_pct", "bodyFat", 1.0),
            ("muscle_mass_kg", "muscleMass", 0.001),
        ):
            v = _safe_opt_float(wl.get(in_k))
            if v is not None and v > 0:
                bc_out[out_k] = round(v * scale, 1)
        profile["body_composition"] = bc_out

    # Attrezzatura (Scarpe / Gear attivi)
    gear_out: list[dict[str, Any]] = []
    for g in _as_list(raw.get("gear")):
        if not isinstance(g, dict):
            continue
        if _safe_str(g.get("status")).upper() not in ("", "ACTIVE"):
            continue
        brand = _safe_str(g.get("brand"))
        model = _safe_str(g.get("model"))
        dist_m = _safe_float(g.get("distanceUsedMeters"))
        max_m = _safe_float(g.get("maxUsageDistanceMeters"))
        item_g: dict[str, Any] = {
            "name": f"{brand} {model}".strip(),
            "type": _safe_str(g.get("gearType")),
            "distance_km": round(dist_m / 1000.0, 1),
        }
        if max_m > 0:
            item_g["max_distance_km"] = round(max_m / 1000.0, 1)
        cnt = _safe_int(g.get("numActivitiesLinked"))
        if cnt > 0:
            item_g["activities"] = cnt
        gear_out.append(item_g)
    if gear_out:
        profile["gear"] = gear_out

    # Calendario Garmin ±7gg
    cal_out: list[dict[str, Any]] = []
    for sc in _as_list(raw.get("calendar")):
        if not isinstance(sc, dict):
            continue
        wk = _as_dict(sc.get("workout"))
        cdate = _safe_str(sc.get("calendarDate") or sc.get("date"))
        wname = _safe_str(wk.get("workoutName") or sc.get("title") or sc.get("workoutName"))
        if not cdate and not wname:
            continue
        cal_item: dict[str, Any] = {
            "date": cdate[:10],
            "workout_id": _safe_int(wk.get("workoutId") or sc.get("workoutId")),
            "name": wname,
            "sport": _safe_str(_as_dict(wk.get("sportType")).get("sportTypeKey")),
        }
        if sc.get("workoutScheduleId"):
            cal_item["schedule_id"] = _safe_int(sc.get("workoutScheduleId"))
        cal_out.append(cal_item)
    if cal_out:
        cal_out.sort(key=lambda x: (x["date"], x["name"]))
        profile["scheduled_calendar"] = cal_out

    return profile


def extract_strength_sets_and_timeline(
    act: dict[str, Any],
    raw_sets: Optional[dict[str, Any]],
) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """
    Estrae:
    - `strength_sets`: riepilogo aggregato per esercizio (compatibile con lo schema v1).
    - `strength_timeline`: sequenza cronologica dei set ACTIVE con `rest_after_sec`.
    """
    ex_sets = _as_list(_as_dict(raw_sets).get("exerciseSets"))
    grouped: dict[tuple[str, str], dict[str, Any]] = {}
    order: list[tuple[str, str]] = []
    timeline: list[dict[str, Any]] = []

    for i, s in enumerate(ex_sets):
        if not isinstance(s, dict):
            continue
        if s.get("setType") != "ACTIVE":
            continue
        exercises = _as_list(s.get("exercises"))
        first_ex = _as_dict(exercises[0]) if exercises else {}
        cat = _safe_str(first_ex.get("category"))
        name = _safe_str(first_ex.get("name")) or cat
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
        reps = _safe_int(s.get("repetitionCount"))
        w_raw = _safe_float(s.get("weight"))
        w_kg = round(w_raw / 1000.0, 2) if w_raw > 0 else 0.0
        dur_sec = _safe_int(s.get("duration"))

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

        # Timeline cronologica con recupero successivo
        tl_item: dict[str, Any] = {
            "idx": len(timeline) + 1,
            "exercise": name,
            "category": cat,
        }
        if reps > 0:
            tl_item["reps"] = reps
        if w_kg > 0.0:
            tl_item["weight_kg"] = w_kg
        if dur_sec > 0:
            tl_item["dur_s"] = dur_sec
        if i + 1 < len(ex_sets) and isinstance(ex_sets[i + 1], dict) and ex_sets[i + 1].get("setType") == "REST":
            rest_dur = _safe_int(ex_sets[i + 1].get("duration"))
            if rest_dur > 0:
                tl_item["rest_after_sec"] = rest_dur
        timeline.append(tl_item)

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
        return out, timeline

    # Fallback su summarizedExerciseSets
    summarized = _as_list(act.get("summarizedExerciseSets"))
    fallback_out: list[dict[str, Any]] = []
    for s in summarized:
        if not isinstance(s, dict):
            continue
        cat = _safe_str(s.get("category"))
        sub = _safe_str(s.get("subCategory")) or cat
        if not sub and not cat:
            continue
        sets_cnt = _safe_int(s.get("sets"))
        reps_cnt = _safe_int(s.get("reps"))
        max_w_kg = round(_safe_float(s.get("maxWeight")) / 1000.0, 2)
        vol_kg = round(_safe_float(s.get("volume")) / 1000.0, 1)
        dur_ms = _safe_float(s.get("duration"))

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
    return fallback_out, []


def extract_activity_laps(raw_splits: Any, sport_type: str) -> list[dict[str, Any]]:
    """Estrae tutti i lap di un'attività in formato compatto."""
    laps_in = _as_list(_as_dict(raw_splits).get("lapDTOs"))
    if not laps_in:
        return []
    is_run = "run" in sport_type.lower()
    out: list[dict[str, Any]] = []
    for i, lap in enumerate(laps_in, start=1):
        if not isinstance(lap, dict):
            continue
        row: dict[str, Any] = {
            "lap": _safe_int(lap.get("lapIndex"), i),
        }
        ltype = _safe_str(lap.get("intensityType"))
        if ltype:
            row["type"] = ltype
        if lap.get("wktStepIndex") is not None and isinstance(lap.get("wktStepIndex"), int):
            row["wkt_step"] = lap["wktStepIndex"]

        dur_s = round(_safe_float(lap.get("duration")), 1)
        if dur_s > 0:
            row["dur_s"] = dur_s
        mov_s = round(_safe_float(lap.get("movingDuration")), 1)
        if mov_s > 0 and abs(mov_s - dur_s) >= 2.0:
            row["moving_s"] = mov_s
        dist_m = round(_safe_float(lap.get("distance")), 1)
        if dist_m > 0:
            row["dist_m"] = dist_m

        avg_spd = _safe_float(lap.get("averageSpeed"))
        if avg_spd > 0.0:
            if is_run and avg_spd > 0.2:
                _, pace_str = format_pace_min_km(avg_spd)
                if pace_str:
                    row["pace"] = pace_str
            else:
                row["avg_spd_kmh"] = round(avg_spd * 3.6, 1)
        gap_spd = _safe_float(lap.get("avgGradeAdjustedSpeed"))
        if is_run and gap_spd > 0.2:
            _, gap_str = format_pace_min_km(gap_spd)
            if gap_str:
                row["gap"] = gap_str
        max_spd = _safe_float(lap.get("maxSpeed"))
        if not is_run and max_spd > 0.2:
            row["max_spd_kmh"] = round(max_spd * 3.6, 1)

        avg_hr = _safe_int(lap.get("averageHR"))
        max_hr = _safe_int(lap.get("maxHR"))
        if avg_hr > 0:
            row["avg_hr"] = avg_hr
        if max_hr > 0:
            row["max_hr"] = max_hr

        cad = _safe_float(lap.get("averageRunCadence") or lap.get("averageBikeCadence"))
        if cad > 0:
            row["cad"] = round(cad, 1)
        max_cad = _safe_float(lap.get("maxRunCadence") or lap.get("maxBikeCadence"))
        if max_cad > 0:
            row["max_cad"] = round(max_cad, 1)

        for out_k, in_k in (
            ("pwr", "averagePower"),
            ("max_pwr", "maxPower"),
            ("np", "normalizedPower"),
            ("compliance_pct", "directWorkoutComplianceScore"),
        ):
            iv = _safe_int(lap.get(in_k))
            if iv > 0:
                row[out_k] = iv

        for out_k, in_k, dec in (
            ("gct_ms", "groundContactTime", 1),
            ("vo_cm", "verticalOscillation", 2),
            ("vr_pct", "verticalRatio", 1),
            ("stride_cm", "strideLength", 1),
            ("elev_gain_m", "elevationGain", 1),
            ("elev_loss_m", "elevationLoss", 1),
        ):
            fv = _safe_float(lap.get(in_k))
            if fv > 0:
                row[out_k] = round(fv, dec)

        out.append(row)
    return out


def extract_activity_split_summaries(raw_split_summaries: Any, sport_type: str) -> list[dict[str, Any]]:
    """Estrae il riepilogo per fase (`splitSummaries`), utile per corsa, sci, forza e bici."""
    items = _as_list(_as_dict(raw_split_summaries).get("splitSummaries"))
    if not items:
        return []
    is_run = "run" in sport_type.lower()
    out: list[dict[str, Any]] = []
    for s in items:
        if not isinstance(s, dict):
            continue
        stype = _safe_str(s.get("splitType"))
        if not stype:
            continue
        row: dict[str, Any] = {"type": stype}
        cnt = _safe_int(s.get("noOfSplits"))
        if cnt > 0:
            row["count"] = cnt
        dur_s = _safe_int(s.get("duration"))
        if dur_s > 0:
            row["dur_s"] = dur_s
        dist_m = _safe_int(s.get("distance"))
        if dist_m > 0:
            row["dist_m"] = dist_m
        avg_spd = _safe_float(s.get("averageSpeed"))
        if avg_spd > 0.0:
            if is_run and avg_spd > 0.2:
                _, p = format_pace_min_km(avg_spd)
                if p:
                    row["pace"] = p
            else:
                row["avg_spd_kmh"] = round(avg_spd * 3.6, 1)
        avg_hr = _safe_int(s.get("averageHR"))
        max_hr = _safe_int(s.get("maxHR"))
        if avg_hr > 0:
            row["avg_hr"] = avg_hr
        if max_hr > 0:
            row["max_hr"] = max_hr
        cad = _safe_float(s.get("averageRunCadence") or s.get("averageBikeCadence"))
        if cad > 0:
            row["cad"] = round(cad, 1)
        eg = _safe_float(s.get("elevationGain"))
        el = _safe_float(s.get("elevationLoss"))
        if eg > 0:
            row["elev_gain_m"] = round(eg, 1)
        if el > 0:
            row["elev_loss_m"] = round(el, 1)
        out.append(row)
    return out


def extract_activity_dynamics(
    act: dict[str, Any],
    detail_summary: Optional[dict[str, Any]],
    hr_zones_raw: Any = None,
    pwr_zones_raw: Any = None,
    weather_raw: Any = None,
    gear_raw: Any = None,
) -> dict[str, Any]:
    """
    Estrae tutte le dinamiche sport-specifiche e metadati avanzati (RPE, feel,
    compliance, meteo °C, scarpe, zone FC/Potenza con soglie reali, fastest splits).
    Mantiene tutte le chiavi dello schema v1.
    """
    src: dict[str, Any] = {}
    if isinstance(detail_summary, dict):
        src.update(detail_summary)
    for k, v in act.items():
        if k not in src or src[k] is None:
            src[k] = v

    dyn: dict[str, Any] = {}

    def _put_float(out_key: str, *in_keys: str, scale: float = 1.0, decimals: int = 1) -> None:
        for ik in in_keys:
            val = _safe_opt_float(src.get(ik))
            if val is not None:
                fval = val * scale
                if fval > 0.0:
                    dyn[out_key] = round(fval, decimals)
                    return

    def _put_int(out_key: str, *in_keys: str) -> None:
        for ik in in_keys:
            val = _safe_opt_float(src.get(ik))
            if val is not None:
                ival = int(round(val))
                if ival > 0:
                    dyn[out_key] = ival
                    return

    # Comuni
    _put_int("moving_duration_sec", "movingDuration")
    _put_int("elapsed_duration_sec", "elapsedDuration")
    _put_int("min_hr", "minHR")
    te_label = _safe_str(src.get("trainingEffectLabel"))
    if te_label and te_label.upper() != "UNKNOWN":
        dyn["training_effect_label"] = te_label
    aer_msg = _safe_str(src.get("aerobicTrainingEffectMessage"))
    if aer_msg:
        dyn["aerobic_te_msg"] = aer_msg
    ana_msg = _safe_str(src.get("anaerobicTrainingEffectMessage"))
    if ana_msg:
        dyn["anaerobic_te_msg"] = ana_msg
    _put_int("moderate_min", "moderateIntensityMinutes")
    _put_int("vigorous_min", "vigorousIntensityMinutes")

    bb_delta = _safe_opt_float(src.get("differenceBodyBattery"))
    if bb_delta is not None:
        bb_int = int(round(bb_delta))
        if bb_int != 0:
            dyn["body_battery_delta"] = bb_int

    _put_float("vo2_max", "vO2MaxValue", decimals=1)
    _put_float("avg_respiration_brpm", "avgRespirationRate", "averageRespirationRate", decimals=1)
    _put_float("min_respiration_brpm", "minRespirationRate", decimals=1)
    _put_float("max_respiration_brpm", "maxRespirationRate", decimals=1)
    _put_int("water_loss_ml", "waterEstimated")
    _put_int("steps", "steps")
    _put_int("laps", "lapCount")
    _put_float("total_work_kj", "totalWork", scale=0.001, decimals=1)

    for out_k, in_k in (("min_temp_c", "minTemperature"), ("avg_temp_c", "averageTemperature"), ("max_temp_c", "maxTemperature")):
        tv = _safe_opt_float(src.get(in_k))
        if tv is not None:
            dyn[out_k] = round(tv, 1)

    # Autovalutazione & compliance
    rpe_raw = _safe_opt_float(src.get("directWorkoutRpe"))
    if rpe_raw is not None and rpe_raw > 0:
        dyn["workout_rpe"] = round(rpe_raw / 10.0, 1) if rpe_raw > 10 else round(rpe_raw, 1)
    feel_raw = _safe_opt_float(src.get("directWorkoutFeel"))
    if feel_raw is not None:
        feel_int = int(round(feel_raw))
        dyn["workout_feel_score"] = feel_int
        dyn["workout_feel"] = _map_workout_feel(feel_int)
    comp = _safe_opt_float(src.get("directWorkoutComplianceScore"))
    if comp is not None and comp > 0:
        dyn["workout_compliance_pct"] = int(round(comp))
    wkt_id = _safe_int(src.get("workoutId") or src.get("associatedWorkoutId"))
    if wkt_id > 0:
        dyn["associated_workout_id"] = wkt_id
    desc = _safe_str(src.get("description"))
    if desc:
        dyn["description"] = desc

    # Zone FC (minuti + soglie reali se disponibili)
    hr_zones: dict[str, float] = {}
    for z in range(1, 6):
        z_sec = _safe_opt_float(src.get(f"hrTimeInZone_{z}"))
        if z_sec is not None:
            z_min = round(z_sec / 60.0, 1)
            if z_min > 0.0:
                hr_zones[f"z{z}"] = z_min
    z_mins_ext, z_bounds_ext = _extract_hr_zone_list(hr_zones_raw)
    if not hr_zones and z_mins_ext:
        hr_zones = z_mins_ext
    if hr_zones:
        dyn["hr_zones_min"] = hr_zones
    if z_bounds_ext:
        dyn["hr_zones_bounds"] = z_bounds_ext

    # Velocità, passo & dislivello
    _put_float("avg_speed_kmh", "averageSpeed", scale=3.6, decimals=2)
    _put_float("avg_moving_speed_kmh", "averageMovingSpeed", scale=3.6, decimals=2)
    _put_float("max_speed_kmh", "maxSpeed", scale=3.6, decimals=2)
    _put_float("elevation_gain_m", "elevationGain", decimals=1)
    _put_float("elevation_loss_m", "elevationLoss", decimals=1)
    _put_float("min_elevation_m", "minElevation", decimals=1)
    _put_float("max_elevation_m", "maxElevation", decimals=1)

    sport_type = _safe_str(_as_dict(act.get("activityType")).get("typeKey")).lower()
    if "run" in sport_type:
        avg_spd = _safe_float(src.get("averageSpeed"))
        if avg_spd > 0.0:
            pace_sec, pace_str = format_pace_min_km(avg_spd)
            if pace_sec > 0:
                dyn["avg_pace_sec_per_km"] = pace_sec
                dyn["avg_pace_min_km"] = pace_str
        mov_spd = _safe_float(src.get("averageMovingSpeed"))
        if mov_spd > 0.0 and avg_spd > 0.0 and abs(mov_spd - avg_spd) > 0.08:
            _, mov_str = format_pace_min_km(mov_spd)
            if mov_str:
                dyn["avg_moving_pace_min_km"] = mov_str
        gap_spd = _safe_float(src.get("avgGradeAdjustedSpeed"))
        if gap_spd > 0.0:
            _, gap_str = format_pace_min_km(gap_spd)
            if gap_str:
                dyn["gap_pace_min_km"] = gap_str

        fs: dict[str, Any] = {}
        f1k = _safe_float(src.get("fastestSplit_1000"))
        if f1k > 0:
            fs["1k_sec"] = round(f1k, 1)
            fs["1k_pace"] = format_duration_hms(f1k)
        f1mi = _safe_float(src.get("fastestSplit_1609"))
        if f1mi > 0:
            fs["1mi_sec"] = round(f1mi, 1)
        f5k = _safe_float(src.get("fastestSplit_5000"))
        if f5k > 0:
            fs["5k_sec"] = round(f5k, 1)
        if fs:
            dyn["fastest_splits"] = fs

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
        z_sec = _safe_opt_float(src.get(f"powerTimeInZone_{z}"))
        if z_sec is not None:
            z_min = round(z_sec / 60.0, 1)
            if z_min > 0.0:
                pwr_zones[f"z{z}"] = z_min
    pz_mins_ext, pz_bounds_ext = _extract_power_zone_list(pwr_zones_raw)
    if not pwr_zones and pz_mins_ext:
        pwr_zones = pz_mins_ext
    if pwr_zones:
        dyn["power_zones_min"] = pwr_zones
    if pz_bounds_ext:
        dyn["power_zones_bounds"] = pz_bounds_ext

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
    _put_int("total_reps", "totalReps", "totalExerciseReps")

    # Meteo & Gear
    weather = _format_weather(weather_raw)
    if weather:
        dyn["weather"] = weather
    gear_names = _format_gear_names(gear_raw)
    if gear_names:
        dyn["gear"] = gear_names

    return dyn


def extract_activities(
    client: Any,
    days: int = 7,
    limit: int = 15,
    include_laps: bool = False,
) -> list[dict[str, Any]]:
    """Scarica e arricchisce le attività recenti (dinamiche, lap, split summaries, meteo, gear, set forza)."""
    days_clamped = max(0, min(days, 30))
    limit_clamped = max(1, min(limit, 30))
    raw_acts = _as_list(client.get_activities(0, limit_clamped))

    cutoff_date = (
        (datetime.date.today() - datetime.timedelta(days=days_clamped)).isoformat()
        if days_clamped > 0
        else ""
    )
    filtered_acts: list[dict[str, Any]] = []
    for act in raw_acts:
        if not isinstance(act, dict):
            continue
        start_local = _safe_str(act.get("startTimeLocal"))
        act_date = start_local[:10] if len(start_local) >= 10 else ""
        if cutoff_date and act_date and act_date < cutoff_date:
            continue
        filtered_acts.append(act)

    def _enrich_one(act: dict[str, Any]) -> dict[str, Any]:
        act_id = _safe_int(act.get("activityId"))
        start_local = _safe_str(act.get("startTimeLocal"))
        act_date = start_local[:10] if len(start_local) >= 10 else ""
        sport_type = _safe_str(_as_dict(act.get("activityType")).get("typeKey"))

        detail_summary: Optional[dict[str, Any]] = None
        raw_sets: Any = None
        raw_splits: Any = None
        raw_split_sum: Any = None
        raw_hr_zones: Any = None
        raw_pwr_zones: Any = None
        raw_weather: Any = None
        raw_gear: Any = None

        if act_id:
            try:
                detail = _as_dict(client.get_activity(act_id))
                if detail:
                    detail_summary = _as_dict(detail.get("summaryDTO")) or detail
            except Exception as e:
                logger.warning(f"Dettagli attività {act_id} non disponibili: {e}")

            is_strength = (
                sport_type in ("strength_training", "fitness_equipment")
                or _safe_int(act.get("totalSets")) > 0
                or bool(act.get("summarizedExerciseSets"))
            )
            if is_strength:
                try:
                    raw_sets = client.get_activity_exercise_sets(act_id)
                except Exception as e:
                    logger.warning(f"Exercise sets {act_id} non disponibili: {e}")

            if include_laps:
                try:
                    raw_splits = client.get_activity_splits(act_id)
                except Exception as e:
                    logger.debug(f"Splits {act_id} non disponibili: {e}")
                try:
                    raw_split_sum = client.get_activity_split_summaries(act_id)
                except Exception as e:
                    logger.debug(f"Split summaries {act_id} non disponibili: {e}")
                try:
                    raw_hr_zones = client.get_activity_hr_in_timezones(act_id)
                except Exception as e:
                    logger.debug(f"HR zones {act_id} non disponibili: {e}")
                if "run" in sport_type.lower() or "cycl" in sport_type.lower() or "bik" in sport_type.lower():
                    try:
                        raw_pwr_zones = client.get_activity_power_in_timezones(act_id)
                    except Exception as e:
                        logger.debug(f"Power zones {act_id} non disponibili: {e}")
                if act.get("hasPolyline"):
                    try:
                        raw_weather = client.get_activity_weather(act_id)
                    except Exception as e:
                        logger.debug(f"Weather {act_id} non disponibile: {e}")
                try:
                    raw_gear = client.get_activity_gear_v2(act_id)
                except Exception as e:
                    logger.debug(f"Gear {act_id} non disponibile: {e}")

        item: dict[str, Any] = {
            "activity_id": act_id,
            "name": _safe_str(act.get("activityName")),
            "sport_type": sport_type,
            "start_local": start_local,
            "date": act_date,
            "duration_seconds": _safe_int(act.get("duration")),
            "distance_meters": _safe_float(act.get("distance")),
            "calories": _safe_float(act.get("calories")),
            "avg_hr": _safe_int(act.get("averageHR")),
            "max_hr": _safe_int(act.get("maxHR")),
            "aerobic_te": _safe_float(act.get("aerobicTrainingEffect")),
            "anaerobic_te": _safe_float(act.get("anaerobicTrainingEffect")),
            "training_load": _safe_float(act.get("activityTrainingLoad")),
        }

        dynamics = extract_activity_dynamics(
            act,
            detail_summary,
            hr_zones_raw=raw_hr_zones,
            pwr_zones_raw=raw_pwr_zones,
            weather_raw=raw_weather,
            gear_raw=raw_gear,
        )
        if dynamics:
            item["dynamics"] = dynamics

        if include_laps:
            split_summaries = extract_activity_split_summaries(raw_split_sum, sport_type)
            if split_summaries:
                item["split_summaries"] = split_summaries
            laps = extract_activity_laps(raw_splits, sport_type)
            if laps:
                item["laps"] = laps

        strength_sets, strength_timeline = extract_strength_sets_and_timeline(act, raw_sets)
        if strength_sets:
            item["strength_sets"] = strength_sets
        if include_laps and strength_timeline:
            item["strength_timeline"] = strength_timeline
        return item

    if not filtered_acts:
        return []
    with ThreadPoolExecutor(max_workers=5) as executor:
        return list(executor.map(_enrich_one, filtered_acts))


def _compute_chart_summary(cols: dict[str, list[Any]], sport_type: str) -> dict[str, Any]:
    summary: dict[str, Any] = {}
    perf_vals = [v for v in cols.get("perf", []) if isinstance(v, (int, float))]
    if perf_vals:
        summary["perf_condition"] = {
            "start": int(perf_vals[0]),
            "min": int(min(perf_vals)),
            "max": int(max(perf_vals)),
            "end": int(perf_vals[-1]),
        }

    hr_vals = [v for v in cols.get("hr", []) if isinstance(v, (int, float)) and v > 0]
    if len(hr_vals) >= 6:
        mid = len(hr_vals) // 2
        h1 = sum(hr_vals[:mid]) / mid
        h2 = sum(hr_vals[mid:]) / (len(hr_vals) - mid)
        summary["hr_first_half_avg"] = int(round(h1))
        summary["hr_second_half_avg"] = int(round(h2))
        summary["cardiac_drift_bpm"] = round(h2 - h1, 1)

    if "run" in sport_type.lower():
        spd_vals = [v for v in cols.get("spd", []) if isinstance(v, (int, float)) and v > 0.5]
        if len(spd_vals) >= 6:
            mid = len(spd_vals) // 2
            s1 = sum(spd_vals[:mid]) / mid
            s2 = sum(spd_vals[mid:]) / (len(spd_vals) - mid)
            _, p1 = format_pace_min_km(s1)
            _, p2 = format_pace_min_km(s2)
            if p1 and p2:
                summary["pace_first_half"] = p1
                summary["pace_second_half"] = p2
    return summary


def extract_activity_chart(client: Any, act: dict[str, Any], max_points: int = 80) -> Optional[dict[str, Any]]:
    """Estrae la serie temporale colonnare compatta di una singola attività."""
    act_id = _safe_int(act.get("activityId"))
    if not act_id:
        return None
    try:
        det = _as_dict(client.get_activity_details(act_id, maxchart=max_points, maxpoly=1))
    except Exception as e:
        logger.debug(f"Chart details {act_id} non disponibili: {e}")
        return None

    md = _as_list(det.get("metricDescriptors"))
    pts = _as_list(det.get("activityDetailMetrics"))
    if not md or not pts:
        return None

    idx_map: dict[str, int] = {}
    for m in md:
        if isinstance(m, dict) and isinstance(m.get("key"), str) and isinstance(m.get("metricsIndex"), int):
            idx_map[m["key"]] = m["metricsIndex"]

    cols: dict[str, list[Any]] = {}
    for short_key, garmin_keys, decimals in _CHART_CHANNELS:
        selected_idx: Optional[int] = None
        for gk in garmin_keys:
            if gk in idx_map:
                selected_idx = idx_map[gk]
                break
        if selected_idx is None:
            continue
        arr: list[Any] = []
        has_val = False
        for p in pts:
            metrics = _as_list(_as_dict(p).get("metrics"))
            raw_v = metrics[selected_idx] if selected_idx < len(metrics) else None
            num_v = _safe_opt_float(raw_v)
            if num_v is not None:
                has_val = True
                arr.append(int(round(num_v)) if decimals == 0 else round(num_v, decimals))
            else:
                arr.append(None)
        if has_val:
            cols[short_key] = arr

    if not cols:
        return None

    sport_type = _safe_str(_as_dict(act.get("activityType")).get("typeKey"))
    start_local = _safe_str(act.get("startTimeLocal"))
    out: dict[str, Any] = {
        "activity_id": act_id,
        "date": start_local[:10] if len(start_local) >= 10 else "",
        "start_local": start_local,
        "name": _safe_str(act.get("activityName")),
        "sport": sport_type,
        "points": len(pts),
    }
    summary_stats = _compute_chart_summary(cols, sport_type)
    if summary_stats:
        out["summary_stats"] = summary_stats
    out["series"] = cols
    return out


def _aggregate_intraday_day(client: Any, req_date: str) -> dict[str, Any]:
    """Aggrega per ora locale (00..23) stress medio/max, Body Battery e passi."""
    stress_buckets: list[list[int]] = [[] for _ in range(24)]
    bb_by_hour: list[Optional[int]] = [None] * 24
    steps_by_hour: list[int] = [0] * 24
    has_stress = False
    has_bb = False
    has_steps = False

    try:
        sd = _as_dict(client.get_all_day_stress(req_date))
        start_gmt_str = _safe_str(sd.get("startTimestampGMT"))
        start_loc_str = _safe_str(sd.get("startTimestampLocal"))
        offset_sec = 0
        if start_gmt_str and start_loc_str:
            try:
                g_dt = datetime.datetime.fromisoformat(start_gmt_str)
                l_dt = datetime.datetime.fromisoformat(start_loc_str)
                offset_sec = int(round((l_dt - g_dt).total_seconds()))
            except Exception:
                offset_sec = 0

        for pair in _as_list(sd.get("stressValuesArray")):
            if not isinstance(pair, list) or len(pair) < 2:
                continue
            ts_ms = _safe_opt_float(pair[0])
            val = _safe_int(pair[1], -1)
            if ts_ms is None or val < 0:
                continue
            loc_dt = datetime.datetime.fromtimestamp(ts_ms / 1000.0 + offset_sec, tz=datetime.timezone.utc)
            if loc_dt.date().isoformat() == req_date:
                stress_buckets[loc_dt.hour].append(val)
                has_stress = True

        bb_descs = _as_list(sd.get("bodyBatteryValueDescriptorsDTOList"))
        bb_idx = 2
        for d in bb_descs:
            if isinstance(d, dict) and d.get("bodyBatteryValueDescriptorKey") == "bodyBatteryLevel":
                bb_idx = _safe_int(d.get("bodyBatteryValueDescriptorIndex"), 2)
                break
        for row in _as_list(sd.get("bodyBatteryValuesArray")):
            if not isinstance(row, list) or len(row) <= bb_idx:
                continue
            ts_ms = _safe_opt_float(row[0])
            val = _safe_opt_float(row[bb_idx])
            if ts_ms is None or val is None or val < 0:
                continue
            loc_dt = datetime.datetime.fromtimestamp(ts_ms / 1000.0 + offset_sec, tz=datetime.timezone.utc)
            if loc_dt.date().isoformat() == req_date:
                bb_by_hour[loc_dt.hour] = int(round(val))
                has_bb = True
    except Exception as e_st:
        logger.debug(f"All-day stress ({req_date}) non disponibile: {e_st}")

    try:
        steps_list = _as_list(client.get_steps_data(req_date))
        offset_sec = 0
        # Ricalcolo offset dal timezone locale di sistema se serve (in Europa +1/+2h)
        try:
            sd_off = _as_dict(client.get_all_day_stress(req_date)) if not has_stress and not has_bb else {}
            if sd_off:
                g_s = _safe_str(sd_off.get("startTimestampGMT"))
                l_s = _safe_str(sd_off.get("startTimestampLocal"))
                if g_s and l_s:
                    offset_sec = int(round((datetime.datetime.fromisoformat(l_s) - datetime.datetime.fromisoformat(g_s)).total_seconds()))
        except Exception:
            pass
        if offset_sec == 0:
            # Usa offset Europe/Rome standard (ricavato via zoneinfo se presente)
            try:
                from zoneinfo import ZoneInfo
                rome = ZoneInfo("Europe/Rome")
                noon = datetime.datetime.fromisoformat(f"{req_date}T12:00:00").replace(tzinfo=rome)
                offset_sec = int(noon.utcoffset().total_seconds()) if noon.utcoffset() else 0
            except Exception:
                offset_sec = 3600

        for bucket in steps_list:
            if not isinstance(bucket, dict):
                continue
            s_iso = _safe_str(bucket.get("startGMT"))
            st_val = _safe_int(bucket.get("steps"))
            if not s_iso or st_val <= 0:
                continue
            try:
                dt_utc = datetime.datetime.fromisoformat(s_iso).replace(tzinfo=datetime.timezone.utc)
                loc_dt = dt_utc + datetime.timedelta(seconds=offset_sec)
                if loc_dt.date().isoformat() == req_date:
                    steps_by_hour[loc_dt.hour] += st_val
                    has_steps = True
            except Exception:
                pass
    except Exception as e_sp:
        logger.debug(f"Steps data ({req_date}) non disponibile: {e_sp}")

    out: dict[str, Any] = {"date": req_date}
    if has_stress:
        out["stress_avg_by_hour"] = [int(round(sum(b) / len(b))) if b else None for b in stress_buckets]
        out["stress_max_by_hour"] = [max(b) if b else None for b in stress_buckets]
    if has_bb:
        out["bb_by_hour"] = bb_by_hour
    if has_steps:
        out["steps_by_hour"] = steps_by_hour
    return out


def extract_activity_charts_payload(
    client: Any,
    days: int = 14,
    limit: int = 12,
    max_points: int = 80,
    intraday_days: int = 3,
    ref_date: Optional[str] = None,
) -> dict[str, Any]:
    """Costruisce il payload per `garmin_activity_charts.json` (curve attività + curve orarie wellness)."""
    days_clamped = max(1, min(days, 30))
    limit_clamped = max(1, min(limit, 20))
    pts_clamped = max(20, min(max_points, 150))
    intra_clamped = max(0, min(intraday_days, 7))
    today_d = datetime.date.fromisoformat(ref_date) if ref_date else datetime.date.today()

    raw_acts = _as_list(client.get_activities(0, max(limit_clamped, 20)))
    cutoff_date = (today_d - datetime.timedelta(days=days_clamped)).isoformat()
    selected: list[dict[str, Any]] = []
    for act in raw_acts:
        if not isinstance(act, dict):
            continue
        start_local = _safe_str(act.get("startTimeLocal"))
        act_date = start_local[:10] if len(start_local) >= 10 else ""
        if act_date and act_date < cutoff_date:
            continue
        selected.append(act)
        if len(selected) >= limit_clamped:
            break

    activities_charts: list[dict[str, Any]] = []
    if selected:
        with ThreadPoolExecutor(max_workers=5) as executor:
            results = list(executor.map(lambda a: extract_activity_chart(client, a, max_points=pts_clamped), selected))
            activities_charts = [r for r in results if r is not None]

    intraday_out: list[dict[str, Any]] = []
    if intra_clamped > 0:
        intra_dates = [(today_d - datetime.timedelta(days=i)).isoformat() for i in range(intra_clamped)]
        with ThreadPoolExecutor(max_workers=3) as executor:
            intra_res = list(executor.map(lambda d: _aggregate_intraday_day(client, d), intra_dates))
            intraday_out = [r for r in intra_res if len(r) > 1]

    return {
        "schema_version": 1,
        "generated_at": datetime.datetime.now().astimezone().isoformat(timespec="seconds"),
        "channels_legend": CHART_CHANNELS_LEGEND,
        "activities": activities_charts,
        "intraday_wellness": intraday_out,
    }


def build_full_local_briefing(
    client: Any,
    days_wellness: int = 7,
    days_activities: int = 14,
    limit_activities: int = 20,
    limit_charts: int = 12,
    max_points: int = 80,
    intraday_days: int = 3,
) -> tuple[dict[str, Any], dict[str, Any]]:
    """Orchestra lo snapshot completo locale per la CLI Antigravity (identico ai 2 file su Drive)."""
    today = datetime.date.today().isoformat()
    with ThreadPoolExecutor(max_workers=4) as executor:
        f_well = executor.submit(extract_wellness_history, client, today, days_wellness, True)
        f_prof = executor.submit(extract_training_profile, client, today)
        f_acts = executor.submit(extract_activities, client, days_activities, limit_activities, True)
        f_charts = executor.submit(extract_activity_charts_payload, client, days_activities, limit_charts, max_points, intraday_days, today)

        wellness_days = f_well.result()
        profile = f_prof.result()
        activities = f_acts.result()
        charts = f_charts.result()

    # Aggancia readiness/ACWR su ciascun giorno di recovery_7d
    readiness_by_date = {
        r["date"]: r
        for r in _as_list(_as_dict(profile.get("training_readiness")).get("daily_7d"))
        if isinstance(r, dict) and r.get("date")
    }
    load_by_date = {
        r["date"]: r
        for r in _as_list(profile.get("training_load_history_28d"))
        if isinstance(r, dict) and r.get("date")
    }
    for d in wellness_days:
        dt = d.get("date", "")
        if dt in readiness_by_date:
            rd = readiness_by_date[dt]
            d["readiness_morning"] = rd.get("morning_score", 0)
            d["recovery_time_hours"] = rd.get("recovery_time_hours", 0.0)
        if dt in load_by_date:
            ld = load_by_date[dt]
            d["acute_load"] = ld.get("acute", 0)
            d["chronic_load"] = ld.get("chronic", 0)
            d["acwr"] = ld.get("acwr", 0.0)
            d["training_status"] = ld.get("status", "")

    now_iso = datetime.datetime.now().astimezone().isoformat(timespec="seconds")
    briefing = {
        "schema_version": 2,
        "generated_at": now_iso,
        "trigger": "CLI_LOCAL",
        "charts_file": "garmin_activity_charts.json",
        "athlete_physiology": profile,
        "recovery_7d": {"daily": wellness_days},
        "recent_activities_14d": activities,
    }
    charts["generated_at"] = now_iso
    charts["briefing_file"] = "garmin_coach_briefing.json"
    return briefing, charts
