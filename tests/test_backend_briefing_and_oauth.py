"""
Unit test per gli endpoint REST Vercel aggiunti/riparati per il briefing mattutino e OAuth Google Drive.
"""
from __future__ import annotations

import datetime
import io
import json
import os
import sys
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

PROJECT_ROOT = Path(__file__).resolve().parent.parent
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

import main


def _call_wsgi(method: str, path: str, query: str = "", body: dict | None = None, headers: dict | None = None):
    raw_body = json.dumps(body).encode("utf-8") if body is not None else b""
    environ = {
        "REQUEST_METHOD": method,
        "PATH_INFO": path,
        "QUERY_STRING": query,
        "CONTENT_LENGTH": str(len(raw_body)),
        "wsgi.input": io.BytesIO(raw_body),
    }
    if headers:
        for k, v in headers.items():
            environ[f"HTTP_{k.upper().replace('-', '_')}"] = v

    captured = {}

    def start_response(status, resp_headers):
        captured["status"] = status
        captured["headers"] = resp_headers

    resp_chunks = main.app(environ, start_response)
    payload = b"".join(resp_chunks).decode("utf-8")
    return captured["status"], json.loads(payload)


class BackendBriefingAndOAuthTest(unittest.TestCase):
    def test_main_and_api_webhook_are_identical(self):
        main_src = (PROJECT_ROOT / "main.py").read_text(encoding="utf-8")
        webhook_src = (PROJECT_ROOT / "api" / "webhook.py").read_text(encoding="utf-8")
        self.assertEqual(main_src, webhook_src)

    def test_wellness_7_days_compact(self):
        fake_client = MagicMock()
        fake_client.get_sleep_data.return_value = {
            "dailySleepDTO": {
                "sleepScores": {"overall": {"value": 84}},
                "sleepTimeSeconds": 27000,
                "deepSleepSeconds": 5400,
                "lightSleepSeconds": 16200,
                "remSleepSeconds": 5400,
                "awakeSleepSeconds": 300,
                "averageRespirationValue": 14.2,
            },
            "sleepLevels": [{"startGMT": "2026-11-21T23:00:00", "endGMT": "2026-11-22T06:00:00", "activityLevel": 0.0}],
            "sleepHeartRate": [{"value": 52, "startGMT": 1763766000000}],
        }
        fake_client.get_hrv_data.return_value = {
            "hrvSummary": {"lastNightAvg": 61.5, "status": "BALANCED"}
        }
        fake_client.get_user_summary.return_value = {
            "totalSteps": 9100,
            "activeKilocalories": 540.0,
            "totalDistanceMeters": 7200.0,
            "restingHeartRate": 49,
            "bodyBatteryHighestValue": 92,
            "bodyBatteryLowestValue": 31,
            "bodyBatteryMostRecentValue": 78,
            "averageStressLevel": 24,
            "maxStressLevel": 68,
            "minHeartRate": 46,
            "maxHeartRate": 152,
            "moderateIntensityMinutes": 25,
            "vigorousIntensityMinutes": 15,
        }
        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/wellness", query="date=2026-11-22&days=7&compact=1")

        self.assertEqual(status, "200 OK")
        self.assertEqual(len(data), 7)
        self.assertEqual(data[0]["date"], "2026-11-22")
        self.assertEqual(data[6]["date"], "2026-11-16")
        self.assertEqual(data[0]["hrv_status"], "BALANCED")
        self.assertEqual(data[0]["body_battery_high"], 92)
        self.assertEqual(data[0]["avg_stress"], 24)
        self.assertEqual(data[0]["sleep_levels"], [])
        self.assertEqual(data[0]["heart_rate_samples"], [])

    def test_activities_filters_recent_days(self):
        today = datetime.date.today()
        recent_str = (today - datetime.timedelta(days=2)).isoformat() + " 18:10:00"
        old_str = (today - datetime.timedelta(days=15)).isoformat() + " 18:10:00"

        fake_client = MagicMock()
        fake_client.get_activities.return_value = [
            {
                "activityId": 101,
                "activityName": "Seduta A W3",
                "activityType": {"typeKey": "strength_training"},
                "startTimeLocal": recent_str,
                "duration": 3600.0,
                "distance": 0.0,
                "calories": 410.0,
                "averageHR": 122.0,
                "maxHR": 155.0,
                "aerobicTrainingEffect": 2.3,
                "anaerobicTrainingEffect": 0.7,
                "activityTrainingLoad": 52.0,
            },
            {
                "activityId": 99,
                "activityName": "Corsa Vecchia",
                "activityType": {"typeKey": "running"},
                "startTimeLocal": old_str,
                "duration": 2400.0,
            },
        ]
        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/activities", query="days=7&limit=15")

        self.assertEqual(status, "200 OK")
        self.assertEqual(len(data), 1)
        self.assertEqual(data[0]["activity_id"], 101)
        self.assertEqual(data[0]["sport_type"], "strength_training")
        self.assertEqual(data[0]["duration_seconds"], 3600)
        self.assertEqual(data[0]["avg_hr"], 122)

    def test_google_oauth_exchange_and_refresh_success_and_errors(self):
        env_patch = {
            "GOOGLE_CLIENT_ID": "web-client-id.apps.googleusercontent.com",
            "GOOGLE_CLIENT_SECRET": "top-secret",
            "APP_SYNC_SECRET": "shared-sync-secret",
        }
        with patch.dict(os.environ, env_patch, clear=False):
            # 1. Secret errato -> 401
            status, data = _call_wsgi(
                "POST",
                "/api/google_oauth/exchange",
                body={"server_auth_code": "4/code"},
                headers={"X-App-Secret": "wrong"},
            )
            self.assertEqual(status, "401 Unauthorized")
            self.assertEqual(data["error"], "unauthorized")

            # 2. Exchange OK -> 200 (senza redirect_uri)
            mock_resp = MagicMock()
            mock_resp.status_code = 200
            mock_resp.json.return_value = {
                "access_token": "ya29.access",
                "refresh_token": "1//refresh",
                "expires_in": 3599,
                "token_type": "Bearer",
                "scope": "https://www.googleapis.com/auth/drive.file",
            }
            with patch.object(main.requests, "post", return_value=mock_resp) as post_mock:
                status, data = _call_wsgi(
                    "POST",
                    "/api/google_oauth/exchange",
                    body={"server_auth_code": "4/code"},
                    headers={"X-App-Secret": "shared-sync-secret"},
                )
            self.assertEqual(status, "200 OK")
            self.assertEqual(data["access_token"], "ya29.access")
            self.assertEqual(data["refresh_token"], "1//refresh")
            sent_data = post_mock.call_args.kwargs["data"]
            self.assertNotIn("redirect_uri", sent_data)
            self.assertEqual(sent_data["grant_type"], "authorization_code")

            # 3. Refresh invalid_grant -> 401
            revoked_resp = MagicMock()
            revoked_resp.status_code = 400
            revoked_resp.text = "invalid_grant"
            revoked_resp.json.return_value = {
                "error": "invalid_grant",
                "error_description": "Token has been expired or revoked.",
            }
            with patch.object(main.requests, "post", return_value=revoked_resp):
                status, data = _call_wsgi(
                    "POST",
                    "/api/google_oauth/refresh",
                    body={"refresh_token": "1//old"},
                    headers={"X-App-Secret": "shared-sync-secret"},
                )
            self.assertEqual(status, "401 Unauthorized")
            self.assertEqual(data["error"], "invalid_grant")

        # 4. Env mancanti -> 503
        with patch.dict(os.environ, {"GOOGLE_CLIENT_ID": "", "GOOGLE_CLIENT_SECRET": "", "APP_SYNC_SECRET": ""}, clear=False):
            status, data = _call_wsgi(
                "POST",
                "/api/google_oauth/refresh",
                body={"refresh_token": "1//rt"},
            )
            self.assertEqual(status, "503 Service Unavailable")
            self.assertEqual(data["error"], "oauth_not_configured")

    def test_activities_extracts_running_dynamics_and_strength_sets(self):
        today = datetime.date.today()
        recent_str = (today - datetime.timedelta(days=1)).isoformat() + " 07:30:00"

        fake_client = MagicMock()
        fake_client.get_activities.return_value = [
            {
                "activityId": 201,
                "activityName": "Corsa Aerobica Z2",
                "activityType": {"typeKey": "running"},
                "startTimeLocal": recent_str,
                "duration": 2400.0,
                "distance": 6000.0,
                "calories": 380.0,
                "averageHR": 148.0,
                "maxHR": 165.0,
                "aerobicTrainingEffect": 3.1,
                "anaerobicTrainingEffect": 0.2,
                "activityTrainingLoad": 68.0,
                "averageSpeed": 2.5,  # 9.0 km/h -> 6:40 min/km
                "avgGradeAdjustedSpeed": 2.6,
                "averageRunningCadenceInStepsPerMinute": 168.5,
                "avgStrideLength": 89.2,
                "avgVerticalOscillation": 8.15,
                "avgVerticalRatio": 9.12,
                "avgGroundContactTime": 274.0,
                "avgPower": 225.0,
                "normPower": 232.0,
                "hrTimeInZone_1": 120.0,
                "hrTimeInZone_2": 1800.0,
                "hrTimeInZone_3": 0.0,
                "vO2MaxValue": 47.0,
                "trainingEffectLabel": "AEROBIC_BASE",
            },
            {
                "activityId": 202,
                "activityName": "Seduta B W3",
                "activityType": {"typeKey": "strength_training"},
                "startTimeLocal": recent_str,
                "duration": 3000.0,
                "calories": 290.0,
                "averageHR": 126.0,
                "maxHR": 158.0,
                "totalSets": 6,
                "totalReps": 50,
                "summarizedExerciseSets": [
                    {
                        "category": "BENCH_PRESS",
                        "subCategory": "DUMBBELL_BENCH_PRESS",
                        "sets": 2,
                        "reps": 20,
                        "maxWeight": 36000,
                        "volume": 720000,
                    }
                ],
            },
        ]

        def _fake_get_activity(act_id):
            if act_id == 201:
                return {
                    "summaryDTO": {
                        "beginPotentialStamina": 100.0,
                        "endPotentialStamina": 74.0,
                        "minAvailableStamina": 72.0,
                    }
                }
            return {}

        fake_client.get_activity.side_effect = _fake_get_activity
        fake_client.get_activity_exercise_sets.return_value = {
            "exerciseSets": [
                {
                    "setType": "ACTIVE",
                    "repetitionCount": 10,
                    "weight": 40000,
                    "exercises": [{"category": "BENCH_PRESS", "name": "DUMBBELL_BENCH_PRESS"}],
                },
                {
                    "setType": "REST",
                    "repetitionCount": None,
                    "weight": None,
                    "exercises": [],
                },
                {
                    "setType": "ACTIVE",
                    "repetitionCount": 8,
                    "weight": 42500,
                    "exercises": [{"category": "BENCH_PRESS", "name": "DUMBBELL_BENCH_PRESS"}],
                },
            ]
        }

        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/activities", query="days=7&limit=15")

        self.assertEqual(status, "200 OK")
        self.assertEqual(len(data), 2)

        run_act = data[0]
        dyn = run_act["dynamics"]
        self.assertEqual(dyn["avg_cadence_spm"], 168.5)
        self.assertEqual(dyn["avg_stride_length_cm"], 89.2)
        self.assertEqual(dyn["avg_ground_contact_time_ms"], 274.0)
        self.assertEqual(dyn["avg_pace_min_km"], "6:40")
        self.assertEqual(dyn["stamina_start_pct"], 100.0)
        self.assertEqual(dyn["stamina_end_pct"], 74.0)
        self.assertEqual(dyn["stamina_min_pct"], 72.0)
        self.assertEqual(dyn["hr_zones_min"], {"z1": 2.0, "z2": 30.0})
        self.assertNotIn("z3", dyn["hr_zones_min"])

        str_act = data[1]
        self.assertEqual(len(str_act["strength_sets"]), 1)
        ex = str_act["strength_sets"][0]
        self.assertEqual(ex["exercise"], "DUMBBELL_BENCH_PRESS")
        self.assertEqual(ex["sets"], 2)
        self.assertEqual(ex["total_reps"], 18)
        self.assertEqual(ex["max_weight_kg"], 42.5)
        self.assertEqual(ex["volume_kg"], 740.0)
        self.assertEqual(len(ex["details"]), 2)

        # Fallback su summarizedExerciseSets se get_activity_exercise_sets fallisce
        fake_client.get_activity_exercise_sets.side_effect = RuntimeError("API error")
        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status_fb, data_fb = _call_wsgi("GET", "/api/activities", query="days=7&limit=15")
        self.assertEqual(status_fb, "200 OK")
        self.assertEqual(data_fb[1]["strength_sets"][0]["max_weight_kg"], 36.0)

    def test_wellness_enriched_hydration_steps_stress_hrv_sleep(self):
        fake_client = MagicMock()
        fake_client.get_sleep_data.return_value = {
            "dailySleepDTO": {
                "sleepScores": {"overall": {"value": 83}},
                "sleepTimeSeconds": 28440,
                "deepSleepSeconds": 3900,
                "lightSleepSeconds": 19500,
                "remSleepSeconds": 5040,
                "awakeSleepSeconds": 300,
                "averageRespirationValue": 15.0,
                "lowestRespirationValue": 9.0,
                "highestRespirationValue": 20.0,
                "sleepScoreFeedback": "POSITIVE_LONG_AND_CALM",
                "sleepScorePersonalizedInsight": "GOOD_SLEEP_MSG",
                "sleepNeed": {"baseline": 480, "actual": 500, "feedback": "INCREASED", "trainingFeedback": "HIGH_ACWR_AND_CHRONIC"},
                "nextSleepNeed": {"actual": 480},
                "awakeCount": 1,
                "avgSleepStress": 20.0,
                "avgHeartRate": 72.0,
                "napTimeSeconds": 1800,
            },
            "restlessMomentsCount": 24,
            "bodyBatteryChange": 53,
        }
        fake_client.get_hrv_data.return_value = {
            "hrvSummary": {
                "lastNightAvg": 37,
                "weeklyAvg": 33,
                "lastNight5MinHigh": 56,
                "status": "BALANCED",
                "feedbackPhrase": "HRV_BALANCED_1",
                "baseline": {"lowUpper": 29, "balancedLow": 32, "balancedUpper": 42},
            }
        }
        fake_client.get_user_summary.return_value = {
            "totalSteps": 9445,
            "dailyStepGoal": 3700,
            "floorsAscended": 14.2,
            "floorsDescended": 16.6,
            "userFloorsAscendedGoal": 15,
            "activeSeconds": 2644,
            "highlyActiveSeconds": 2516,
            "sedentarySeconds": 38044,
            "activeKilocalories": 614.0,
            "totalDistanceMeters": 8294.0,
            "restingHeartRate": 67,
            "bodyBatteryHighestValue": 77,
            "bodyBatteryLowestValue": 24,
            "bodyBatteryMostRecentValue": 32,
            "bodyBatteryAtWakeTime": 77,
            "bodyBatteryChargedValue": 54,
            "bodyBatteryDrainedValue": 46,
            "bodyBatteryDuringSleep": 53,
            "bodyBatteryDynamicFeedbackEvent": {"feedbackShortType": "DAY_RECOVERING"},
            "averageStressLevel": 25,
            "maxStressLevel": 91,
            "stressQualifier": "BALANCED",
            "restStressDuration": 39840,
            "lowStressDuration": 15840,
            "mediumStressDuration": 3120,
            "highStressDuration": 420,
            "activityStressDuration": 4380,
            "stressPercentage": 27.1,
        }
        fake_client.get_daily_hydration_stats.return_value = [
            {"calendarDate": "2026-12-29", "valueInML": 2250.0, "goalInML": 3249.0},
            {"calendarDate": "2026-12-28", "valueInML": 3750.0, "goalInML": 3593.0},
        ]
        fake_client.get_hydration_data.return_value = {
            "valueInML": 2250.0,
            "goalInML": 3249.0,
            "sweatLossInML": 449.0,
            "activityIntakeInML": 0.0,
        }
        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/wellness", query="date=2026-12-29&days=2&compact=1")

        self.assertEqual(status, "200 OK")
        self.assertEqual(len(data), 2)
        today = data[0]
        self.assertEqual(today["hrv_weekly_avg"], 33.0)
        self.assertEqual(today["hrv_baseline_low"], 32)
        self.assertEqual(today["hrv_baseline_upper"], 42)
        self.assertEqual(today["hrv_5min_high"], 56)
        self.assertEqual(today["sleep_need_min"], 500)
        self.assertEqual(today["restless_moments"], 24)
        self.assertEqual(today["sleep_bb_change"], 53)
        self.assertEqual(today["nap_min"], 30)
        self.assertEqual(today["hydration_ml"], 2250)
        self.assertEqual(today["hydration_goal_ml"], 3249)
        self.assertEqual(today["sweat_loss_ml"], 449)
        self.assertEqual(today["step_goal"], 3700)
        self.assertEqual(today["sedentary_min"], 38044 // 60)
        self.assertEqual(today["stress_qualifier"], "BALANCED")
        self.assertEqual(today["stress_high_min"], 7)
        self.assertEqual(data[1]["hydration_ml"], 3750)

    def test_training_profile_endpoint(self):
        fake_client = MagicMock()
        fake_client.get_devices.return_value = [{"productDisplayName": "Forerunner 955 Solar"}]
        fake_client.get_training_status.return_value = {
            "mostRecentVO2Max": {
                "generic": {"calendarDate": "2026-12-29", "vo2MaxPreciseValue": 45.6, "vo2MaxValue": 46.0, "sport": "RUNNING"},
                "heatAltitudeAcclimation": {"altitudeAcclimation": 1100, "altitudeTrend": "ACCLIMATIZED", "currentAltitude": 81, "heatAcclimationPercentage": 0},
            },
            "mostRecentTrainingStatus": {
                "latestTrainingStatusData": {
                    "3464654654": {
                        "calendarDate": "2026-12-29",
                        "trainingStatus": 3,
                        "trainingStatusFeedbackPhrase": "OVERREACHING_5",
                        "fitnessTrend": 2,
                        "primaryTrainingDevice": True,
                        "acuteTrainingLoadDTO": {
                            "dailyTrainingLoadAcute": 817,
                            "dailyTrainingLoadChronic": 387,
                            "minTrainingLoadChronic": 309.6,
                            "maxTrainingLoadChronic": 580.5,
                            "dailyAcuteChronicWorkloadRatio": 2.1,
                            "acwrStatus": "VERY_HIGH",
                            "acwrPercent": 100,
                        },
                    }
                }
            },
            "mostRecentTrainingLoadBalance": {
                "metricsTrainingLoadBalanceDTOMap": {
                    "3464654654": {
                        "calendarDate": "2026-12-29",
                        "monthlyLoadAerobicLow": 514.2,
                        "monthlyLoadAerobicLowTargetMin": 157,
                        "monthlyLoadAerobicLowTargetMax": 420,
                        "monthlyLoadAerobicHigh": 238.8,
                        "monthlyLoadAerobicHighTargetMin": 324,
                        "monthlyLoadAerobicHighTargetMax": 586,
                        "monthlyLoadAnaerobic": 624.1,
                        "monthlyLoadAnaerobicTargetMin": 0,
                        "monthlyLoadAnaerobicTargetMax": 262,
                        "trainingBalanceFeedbackPhrase": "AEROBIC_HIGH_SHORTAGE",
                        "primaryTrainingDevice": True,
                    }
                }
            },
        }
        fake_client.get_max_metrics_range.return_value = [
            {"generic": {"calendarDate": "2026-10-05", "vo2MaxPreciseValue": 46.8, "sport": "RUNNING"}},
            {"generic": {"calendarDate": "2026-12-29", "vo2MaxPreciseValue": 45.6, "sport": "RUNNING"}},
        ]
        fake_client.get_lactate_threshold.side_effect = [
            {
                "speed_and_heart_rate": {"calendarDate": "2026-12-29T19:33:19", "speed": 0.30833247, "heartRate": 190, "heartRateCycling": 190},
                "power": {"functionalThresholdPower": 313, "weight": 71.0, "powerToWeight": 4.408},
            },
            {
                "speed": [{"from": "2026-10-12", "value": 0.30833247}, {"from": "2026-12-17", "value": 0.30277693}, {"from": "2026-12-29", "value": 0.30833247}],
                "heart_rate": [{"from": "2026-10-12", "value": 193.0}, {"from": "2026-12-29", "value": 190.0}],
                "power": [{"from": "2026-10-12", "value": 322.0}, {"from": "2026-12-29", "value": 313.0}],
            },
        ]
        fake_client.get_weekly_training_status.return_value = {
            "reportData": {
                "3464654654": [
                    {"calendarDate": "2026-12-29", "trainingStatusFeedbackPhrase": "OVERREACHING_5", "acuteTrainingLoadDTO": {"dailyTrainingLoadAcute": 817, "dailyTrainingLoadChronic": 387, "dailyAcuteChronicWorkloadRatio": 2.1, "acwrStatus": "VERY_HIGH"}},
                ]
            }
        }
        fake_client.get_training_readiness_range.return_value = [
            {"calendarDate": "2026-12-29", "timestampLocal": "2026-12-29T08:08:02.0", "score": 50, "level": "MODERATE", "recoveryTime": 1165, "acuteLoad": 520, "sleepScore": 84, "sleepScoreFactorFeedback": "GOOD", "hrvFactorFeedback": "BALANCED", "hrvWeeklyAverage": 35},
            {"calendarDate": "2026-12-29", "timestampLocal": "2026-12-29T19:29:19.0", "score": 7, "level": "POOR", "recoveryTime": 3330, "acuteLoad": 817, "feedbackShort": "LET_YOUR_BODY_RECOVER", "sleepScore": 84, "sleepScoreFactorFeedback": "GOOD", "hrvFactorFeedback": "UNBALANCED", "hrvWeeklyAverage": 34},
        ]
        fake_client.get_morning_training_readiness.return_value = {
            "calendarDate": "2026-12-29", "timestampLocal": "2026-12-29T08:08:02.0", "score": 50, "level": "MODERATE", "recoveryTime": 1165, "sleepScore": 84, "sleepScoreFactorFeedback": "GOOD", "hrvFactorFeedback": "BALANCED", "hrvWeeklyAverage": 35,
        }
        fake_client.get_heart_rate_zones.return_value = [
            {"sport": "RUNNING", "trainingMethod": "LACTATE_THRESHOLD", "maxHeartRateUsed": 209, "restingHeartRateUsed": 68, "lactateThresholdHeartRateUsed": 190, "zone1Floor": 124, "zone2Floor": 152, "zone3Floor": 171, "zone4Floor": 181, "zone5Floor": 192},
        ]
        fake_client.get_power_zones.return_value = [
            {"sport": "RUNNING", "functionalThresholdPower": 313.0, "zone1Floor": 204.0, "zone2Floor": 252.0, "zone3Floor": 281.0, "zone4Floor": 313.0, "zone5Floor": 358.0},
        ]
        fake_client.get_race_predictions.side_effect = [
            {"calendarDate": "2026-12-29", "time5K": 1707, "time10K": 3780, "timeHalfMarathon": 8806, "timeMarathon": 19997},
            [
                {"calendarDate": "2026-09-30", "time10K": 3983},
                {"calendarDate": "2026-11-30", "time10K": 3840},
                {"calendarDate": "2026-12-29", "time10K": 3780},
            ],
        ]
        fake_client.get_endurance_score.return_value = {"avg": 5004, "max": 5296}
        fake_client.get_hill_score.return_value = {"maxScore": 20, "hillScoreDTOList": [{"calendarDate": "2026-12-29", "overallScore": 18, "strengthScore": 18, "enduranceScore": 8, "trend": "STEADY"}]}
        fake_client.get_fitness_age_details.return_value = {"chronologicalAge": 21, "fitnessAge": 19.5, "achievableFitnessAge": 18.0, "components": {"bmi": {"value": 24.6}}}
        fake_client.get_personal_record_types.return_value = [{"id": 3, "key": "pr.label.5k.run"}]
        fake_client.get_personal_record.return_value = [{"typeId": 3, "activityType": "running", "value": 1877.0, "activityStartDateTimeLocalFormatted": "2025-10-01T18:01:21.0", "activityName": "5K Test"}]
        fake_client.get_latest_weight.return_value = {"weight": 71000.0, "timestampGMT": 1797513045000}
        fake_client.get_gear_list.return_value = [{"brand": "Nike", "model": "Phantom", "gearType": "SHOES", "status": "ACTIVE", "distanceUsedMeters": 79478.0, "maxUsageDistanceMeters": 650000.0, "numActivitiesLinked": 47}]
        fake_client.get_scheduled_workouts_by_period.return_value = [{"calendarDate": "2026-12-29", "workoutScheduleId": 1, "workout": {"workoutId": 10, "workoutName": "Corsa Volpe W9", "sportType": {"sportTypeKey": "running"}}}]

        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/training_profile", query="date=2026-12-29")

        self.assertEqual(status, "200 OK")
        self.assertEqual(data["device"], "Forerunner 955 Solar")
        self.assertEqual(data["vo2_max"]["running_precise"], 45.6)
        self.assertEqual(len(data["vo2_max"]["history_90d"]), 2)
        self.assertEqual(data["lactate_threshold"]["pace_min_km"], "5:24")
        self.assertEqual(data["lactate_threshold"]["hr_bpm"], 190)
        self.assertEqual(data["lactate_threshold"]["power_w"], 313)
        self.assertEqual(data["training_status"]["acwr"], 2.1)
        self.assertEqual(data["training_status"]["phrase"], "OVERREACHING_5")
        self.assertEqual(data["load_focus_4w"]["feedback"], "AEROBIC_HIGH_SHORTAGE")
        self.assertEqual(data["training_readiness"]["current"]["score"], 7)
        self.assertEqual(data["training_readiness"]["current"]["recovery_time_hours"], 55.5)
        self.assertEqual(data["training_readiness"]["current"]["sleep_score"], 84)
        self.assertEqual(data["training_readiness"]["current"]["sleep_feedback"], "GOOD")
        self.assertEqual(data["training_readiness"]["current"]["hrv_status"], "UNBALANCED")
        self.assertEqual(data["training_readiness"]["current"]["hrv_weekly_avg"], 34)
        self.assertEqual(data["hr_zones_by_sport"]["RUNNING"]["max_hr"], 209)
        self.assertEqual(data["power_zones_by_sport"]["RUNNING"]["ftp_w"], 313)
        self.assertEqual(data["race_predictions"]["10k"], "1:03:00")
        self.assertEqual(data["race_predictions"]["delta_90d_10k_sec"], -203)
        self.assertEqual(data["endurance_score"]["avg_30d"], 5004)
        self.assertEqual(data["hill_score"]["overall"], 18)
        self.assertEqual(data["body_composition"]["weight_kg"], 71.0)
        self.assertEqual(data["personal_records"][0]["record"], "5k_run")
        self.assertEqual(data["gear"][0]["distance_km"], 79.5)
        self.assertEqual(data["scheduled_calendar"][0]["name"], "Corsa Volpe W9")

    def test_activities_include_laps_weather_bounds_and_strength_timeline(self):
        today = datetime.date.today().isoformat()
        fake_client = MagicMock()
        fake_client.get_activities.return_value = [
            {
                "activityId": 301,
                "activityName": "Volpe W9",
                "activityType": {"typeKey": "running"},
                "startTimeLocal": f"{today} 18:22:00",
                "duration": 2488.8,
                "distance": 5077.4,
                "calories": 435.0,
                "averageHR": 167.0,
                "maxHR": 210.0,
                "hasPolyline": True,
                "fastestSplit_1000": 254.0,
            },
            {
                "activityId": 302,
                "activityName": "Seduta A",
                "activityType": {"typeKey": "strength_training"},
                "startTimeLocal": f"{today} 19:14:00",
                "duration": 2400.0,
                "totalSets": 2,
            },
        ]
        fake_client.get_activity.side_effect = [
            {"summaryDTO": {"directWorkoutRpe": 50, "directWorkoutFeel": 100, "directWorkoutComplianceScore": 89, "aerobicTrainingEffectMessage": "IMPROVING_AEROBIC_FITNESS_2"}},
            {"summaryDTO": {}},
        ]
        fake_client.get_activity_splits.side_effect = [
            {"lapDTOs": [{"lapIndex": 1, "intensityType": "WARMUP", "duration": 407.0, "distance": 1000.0, "averageSpeed": 2.457, "averageHR": 116, "maxHR": 142, "averageRunCadence": 148.2, "averagePower": 243, "groundContactTime": 284.3}]},
            {"lapDTOs": []},
        ]
        fake_client.get_activity_split_summaries.side_effect = [
            {"splitSummaries": [{"splitType": "INTERVAL_ACTIVE", "noOfSplits": 4, "duration": 313, "distance": 1208, "averageSpeed": 3.852, "averageHR": 198, "maxHR": 210}]},
            {"splitSummaries": []},
        ]
        fake_client.get_activity_hr_in_timezones.side_effect = [
            [{"zoneNumber": 1, "secsInZone": 220, "zoneLowBoundary": 125}, {"zoneNumber": 2, "secsInZone": 770, "zoneLowBoundary": 154}],
            [],
        ]
        fake_client.get_activity_power_in_timezones.return_value = [{"zoneNumber": 1, "secsInZone": 600, "zoneLowBoundary": 207}]
        fake_client.get_activity_weather.return_value = {"temp": 39, "apparentTemp": 39, "relativeHumidity": 99, "windSpeed": 10, "windDirectionCompassPoint": "n"}
        fake_client.get_activity_gear_v2.side_effect = [
            [{"brand": "Nike", "model": "Phantom", "distanceUsedMeters": 79500.0}],
            [],
        ]
        fake_client.get_activity_exercise_sets.return_value = {
            "exerciseSets": [
                {"setType": "ACTIVE", "repetitionCount": 12, "weight": 30000, "duration": 40, "exercises": [{"category": "ROW", "name": "SEATED_ROW"}]},
                {"setType": "REST", "duration": 90, "exercises": []},
                {"setType": "ACTIVE", "repetitionCount": 10, "weight": 35000, "duration": 38, "exercises": [{"category": "ROW", "name": "SEATED_ROW"}]},
            ]
        }
        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/activities", query="days=14&limit=20&include_laps=1")

        self.assertEqual(status, "200 OK")
        run = data[0]
        self.assertEqual(run["dynamics"]["workout_rpe"], 5.0)
        self.assertEqual(run["dynamics"]["workout_feel"], "VERY_STRONG")
        self.assertEqual(run["dynamics"]["workout_compliance_pct"], 89)
        self.assertEqual(run["dynamics"]["hr_zones_bounds"], {"z1": 125, "z2": 154})
        self.assertEqual(run["dynamics"]["weather"]["temp_c"], 3.9)
        self.assertEqual(run["dynamics"]["weather"]["wind_kmh"], 16.1)
        self.assertEqual(run["dynamics"]["gear"], ["Nike Phantom (79.5 km)"])
        self.assertEqual(run["laps"][0]["pace"], "6:47")
        self.assertEqual(run["split_summaries"][0]["type"], "INTERVAL_ACTIVE")

        strength = data[1]
        self.assertEqual(len(strength["strength_timeline"]), 2)
        self.assertEqual(strength["strength_timeline"][0]["rest_after_sec"], 90)
        self.assertEqual(strength["strength_timeline"][1]["weight_kg"], 35.0)

    def test_activity_charts_and_intraday_aggregation(self):
        today = datetime.date.today().isoformat()
        fake_client = MagicMock()
        fake_client.get_activities.return_value = [
            {"activityId": 401, "activityName": "Corsa Lunga", "activityType": {"typeKey": "running"}, "startTimeLocal": f"{today} 08:00:00"},
        ]
        fake_client.get_activity_details.return_value = {
            "metricDescriptors": [
                {"key": "sumDuration", "metricsIndex": 0},
                {"key": "directHeartRate", "metricsIndex": 1},
                {"key": "directSpeed", "metricsIndex": 2},
                {"key": "directPerformanceCondition", "metricsIndex": 3},
            ],
            "activityDetailMetrics": [
                {"metrics": [0, 140, 2.5, 2]},
                {"metrics": [30, 142, 2.5, 1]},
                {"metrics": [60, 144, 2.5, 0]},
                {"metrics": [90, 150, 2.4, -1]},
                {"metrics": [120, 152, 2.4, -1]},
                {"metrics": [150, 154, 2.4, -2]},
            ],
        }
        # Epoch locale = UTC+1 (3600s) -> 07:00 UTC = 08:00 locale
        ts_08_utc = int(datetime.datetime.fromisoformat(f"{today}T07:00:00+00:00").timestamp() * 1000)
        fake_client.get_all_day_stress.return_value = {
            "startTimestampGMT": f"{today}T00:00:00.0",
            "startTimestampLocal": f"{today}T01:00:00.0",
            "stressValuesArray": [[ts_08_utc, 20], [ts_08_utc + 180000, 40], [ts_08_utc + 360000, -1]],
            "bodyBatteryValueDescriptorsDTOList": [{"bodyBatteryValueDescriptorIndex": 2, "bodyBatteryValueDescriptorKey": "bodyBatteryLevel"}],
            "bodyBatteryValuesArray": [[ts_08_utc, "MEASURED", 80, 3.0]],
        }
        fake_client.get_steps_data.return_value = [
            {"startGMT": f"{today}T07:00:00.0", "steps": 300},
            {"startGMT": f"{today}T07:15:00.0", "steps": 250},
        ]
        fake_mgr = MagicMock()
        fake_mgr.connect.return_value = fake_client

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = _call_wsgi("GET", "/api/activity_charts", query="days=14&limit=12&max_points=80&intraday_days=1")

        self.assertEqual(status, "200 OK")
        self.assertEqual(len(data["activities"]), 1)
        act = data["activities"][0]
        self.assertEqual(act["series"]["hr"], [140, 142, 144, 150, 152, 154])
        self.assertEqual(act["summary_stats"]["perf_condition"], {"start": 2, "min": -2, "max": 2, "end": -2})
        self.assertEqual(act["summary_stats"]["cardiac_drift_bpm"], 10.0)
        intra = data["intraday_wellness"][0]
        self.assertEqual(intra["stress_avg_by_hour"][8], 30)
        self.assertEqual(intra["stress_max_by_hour"][8], 40)
        self.assertEqual(intra["bb_by_hour"][8], 80)
        self.assertEqual(intra["steps_by_hour"][8], 550)

    def test_plan_overview_and_schedule_workout(self):
        status, data = _call_wsgi("GET", "/api/plan_overview")
        self.assertEqual(status, "200 OK")
        self.assertEqual(data["primary_plan"], "CORSA_10K")
        plan_map = {p["plan"]: p for p in data["plans"]}
        self.assertIn("CORSA_10K", plan_map)
        self.assertIn("PALESTRA", plan_map)
        self.assertIn("VOLPE_2", plan_map)
        self.assertIn("CYCLETTE_Z2", plan_map)
        self.assertEqual(len(plan_map["CORSA_10K"]["weeks"]), 13)
        first_session = plan_map["CORSA_10K"]["weeks"][0]["sessions"][0]
        self.assertTrue(len(first_session["step_blocks"]) >= 2)

        # Invalid input -> 400
        bad_status, _ = _call_wsgi(
            "POST",
            "/api/schedule_workout",
            body={"workout_id": 123, "date": "not-a-date"},
        )
        self.assertEqual(bad_status, "400 Bad Request")

        # Valid input -> 200
        fake_mgr = MagicMock()
        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            ok_status, ok_data = _call_wsgi(
                "POST",
                "/api/schedule_workout",
                body={"workout_id": 999, "date": "2027-01-10"},
            )
        self.assertEqual(ok_status, "200 OK")
        self.assertEqual(ok_data["status"], "ok")
        fake_mgr.schedule_workout.assert_called_once_with(999, "2027-01-10")


if __name__ == "__main__":
    unittest.main()
