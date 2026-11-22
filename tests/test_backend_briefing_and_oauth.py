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


if __name__ == "__main__":
    unittest.main()
