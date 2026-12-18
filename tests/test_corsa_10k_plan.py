"""
Unit test per il piano CORSA_10K (W1..W13), serializzazione payload Garmin,
rilevamento nome seduta e endpoint /api/apply_plan_week.
"""
from __future__ import annotations

import io
import json
import sys
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

PROJECT_ROOT = Path(__file__).resolve().parent.parent
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

import main
from garmin_core.coach_plan import (
    CORSA_10K_WEEK_CONFIG,
    build_corsa_10k_workout,
    detect_coach_seduta_from_name,
)
from garmin_core.garmin_client import build_garmin_workout_payload


class Corsa10KPlanTest(unittest.TestCase):
    def test_week_config_has_all_13_weeks(self):
        self.assertEqual(sorted(CORSA_10K_WEEK_CONFIG.keys()), list(range(1, 14)))

    def test_all_weeks_and_sessions_build_valid_garmin_payloads(self):
        for week in range(1, 14):
            for seduta in ("MAR", "DOM"):
                prop = build_corsa_10k_workout(seduta, week)
                self.assertEqual(prop.sport_type, "running")
                self.assertTrue(prop.items, f"Items vuoti per W{week} {seduta}")
                payload = build_garmin_workout_payload(prop)
                self.assertEqual(payload["sportType"]["sportTypeKey"], "running")
                steps = payload["workoutSegments"][0]["workoutSteps"]
                self.assertTrue(steps, f"Steps vuoti nel payload Garmin per W{week} {seduta}")

    def test_detect_coach_seduta_from_name(self):
        self.assertEqual(
            detect_coach_seduta_from_name("Martedì - Corsa 10K (W10)"),
            ("CORSA_10K_MAR", 10),
        )
        self.assertEqual(
            detect_coach_seduta_from_name("Domenica - Lungo 10K (W13)"),
            ("CORSA_10K_DOM", 13),
        )
        self.assertEqual(
            detect_coach_seduta_from_name("Lunedì - Seduta A (W5)"),
            ("A", 5),
        )
        self.assertEqual(
            detect_coach_seduta_from_name("Corsa e traino Volpe (W6)"),
            ("VOLPE", 6),
        )

    def test_apply_plan_week_corsa_10k_all_and_single(self):
        fake_mgr = MagicMock()
        fake_mgr.upload_proposal.side_effect = lambda prop, replace_existing=True: {
            "workoutId": 999,
            "workoutName": prop.workout_name,
        }

        def call_apply(body_dict: dict):
            raw = json.dumps(body_dict).encode("utf-8")
            environ = {
                "REQUEST_METHOD": "POST",
                "PATH_INFO": "/api/apply_plan_week",
                "QUERY_STRING": "",
                "CONTENT_LENGTH": str(len(raw)),
                "wsgi.input": io.BytesIO(raw),
            }
            captured = {}

            def start_response(status, headers):
                captured["status"] = status

            resp = b"".join(main.app(environ, start_response)).decode("utf-8")
            return captured["status"], json.loads(resp)

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            status, data = call_apply({"plan": "CORSA_10K", "week": 1, "seduta": "ALL"})
            self.assertEqual(status, "200 OK")
            self.assertEqual(data["status"], "ok")
            self.assertEqual(
                data["workouts"],
                ["Martedì - Corsa 10K (W1)", "Domenica - Lungo 10K (W1)"],
            )

            status_dom, data_dom = call_apply({"plan": "CORSA_10K", "week": 10, "seduta": "DOM"})
            self.assertEqual(status_dom, "200 OK")
            self.assertEqual(data_dom["workouts"], ["Domenica - Lungo 10K (W10)"])

    def test_delete_workout_returns_200_ok(self):
        fake_mgr = MagicMock()
        raw = json.dumps({"workout_id": 12345}).encode("utf-8")
        environ = {
            "REQUEST_METHOD": "POST",
            "PATH_INFO": "/api/delete_workout",
            "QUERY_STRING": "",
            "CONTENT_LENGTH": str(len(raw)),
            "wsgi.input": io.BytesIO(raw),
        }
        captured = {}

        def start_response(status, headers):
            captured["status"] = status

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            resp = b"".join(main.app(environ, start_response)).decode("utf-8")

        data = json.loads(resp)
        self.assertEqual(captured["status"], "200 OK")
        self.assertEqual(data["status"], "ok")
        self.assertEqual(data["deleted_workout_id"], 12345)
        fake_mgr.delete_workout.assert_called_once_with(12345)


if __name__ == "__main__":
    unittest.main()
