"""
Unit test per i piani CORSA_10K (W1..W13) e VOLPE_2 (W1..W8 A/B), serializzazione payload Garmin,
rilevamento nome seduta, endpoint /api/apply_plan_week e regex replace_existing W10..W13.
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
    CYCLETTE_Z2_WEEK_CONFIG,
    VOLPE_2_WEEK_CONFIG,
    build_corsa_10k_workout,
    build_cyclette_z2_workout,
    build_volpe_2_workout,
    build_volpe_running_workout,
    detect_coach_seduta_from_name,
)
from garmin_core.garmin_client import GarminWorkoutManager, build_garmin_workout_payload


class Corsa10KPlanTest(unittest.TestCase):
    def _call_apply(self, body_dict: dict):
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

    def test_week_config_has_all_13_weeks(self):
        self.assertEqual(sorted(CORSA_10K_WEEK_CONFIG.keys()), list(range(1, 14)))
        self.assertIsNotNone(CORSA_10K_WEEK_CONFIG[1]["mar"])
        for week in range(2, 14):
            self.assertIsNone(CORSA_10K_WEEK_CONFIG[week]["mar"])
        deload_weeks = [w for w, c in CORSA_10K_WEEK_CONFIG.items() if c["is_deload"]]
        self.assertEqual(deload_weeks, [5, 9, 12, 13])
        self.assertEqual(CORSA_10K_WEEK_CONFIG[7]["dom"].get("finish_z3_sec"), 600)
        self.assertNotIn("finish_z3_sec", CORSA_10K_WEEK_CONFIG[6]["dom"])
        self.assertNotIn("finish_z3_sec", CORSA_10K_WEEK_CONFIG[8]["dom"])

    def test_all_weeks_and_sessions_build_valid_garmin_payloads(self):
        for week in range(1, 14):
            prop_mar = build_corsa_10k_workout("MAR", week)
            if week == 1:
                self.assertEqual(prop_mar.workout_name, "Martedì - Corsa 10K (W1)")
            else:
                self.assertEqual(prop_mar.workout_name, f"Domenica - Lungo 10K (W{week})")

            prop_dom = build_corsa_10k_workout("DOM", week)
            self.assertEqual(prop_dom.workout_name, f"Domenica - Lungo 10K (W{week})")

            for prop in (prop_mar, prop_dom):
                self.assertEqual(prop.sport_type, "running")
                self.assertTrue(prop.items, f"Items vuoti per W{week}")
                payload = build_garmin_workout_payload(prop)
                self.assertEqual(payload["sportType"]["sportTypeKey"], "running")
                steps = payload["workoutSegments"][0]["workoutSteps"]
                self.assertTrue(steps, f"Steps vuoti nel payload Garmin per W{week}")

        # W7 DOM: warmup + Z2 + Z3 bassa + cooldown (4 step)
        payload_w7 = build_garmin_workout_payload(build_corsa_10k_workout("DOM", 7))
        steps_w7 = payload_w7["workoutSegments"][0]["workoutSteps"]
        self.assertEqual(len(steps_w7), 4)
        self.assertEqual(steps_w7[1]["zoneNumber"], 2)
        self.assertEqual(steps_w7[2]["zoneNumber"], 3)

        # W8 DOM: warmup + Z2 pura + cooldown (3 step)
        payload_w8 = build_garmin_workout_payload(build_corsa_10k_workout("DOM", 8))
        steps_w8 = payload_w8["workoutSegments"][0]["workoutSteps"]
        self.assertEqual(len(steps_w8), 3)
        self.assertEqual(steps_w8[1]["zoneNumber"], 2)

        # W10-W12 DOM: warmup + Z2 interval + repeat_intervals con pace.zone + cooldown
        for week in (10, 11, 12):
            payload = build_garmin_workout_payload(build_corsa_10k_workout("DOM", week))
            steps = payload["workoutSegments"][0]["workoutSteps"]
            self.assertEqual(steps[1]["stepType"]["stepTypeKey"], "interval")
            self.assertEqual(steps[1]["targetType"]["workoutTargetTypeKey"], "heart.rate.zone")
            self.assertEqual(steps[1]["zoneNumber"], 2)
            self.assertEqual(steps[2]["type"], "RepeatGroupDTO")
            work_step = steps[2]["workoutSteps"][0]
            self.assertEqual(work_step["targetType"]["workoutTargetTypeKey"], "pace.zone")

        # W13 DOM: test 10000 m con pace.zone
        payload_w13 = build_garmin_workout_payload(build_corsa_10k_workout("DOM", 13))
        steps_w13 = payload_w13["workoutSegments"][0]["workoutSteps"]
        test_step = steps_w13[1]
        self.assertEqual(test_step["endCondition"]["conditionTypeKey"], "distance")
        self.assertEqual(test_step["endConditionValue"], 10000.0)
        self.assertEqual(test_step["targetType"]["workoutTargetTypeKey"], "pace.zone")

    def test_volpe_2_week_config_and_all_16_payloads(self):
        self.assertEqual(sorted(VOLPE_2_WEEK_CONFIG.keys()), list(range(1, 9)))

        for week in range(1, 9):
            prop_a = build_volpe_2_workout("A", week)
            payload_a = build_garmin_workout_payload(prop_a)
            steps_a = payload_a["workoutSegments"][0]["workoutSteps"]
            self.assertEqual(prop_a.workout_name, f"Martedì - Volpe 2 Seduta A (W{week})")

            if week % 2 == 1:
                # CARICO: cardio_training con salite 50m a tasto LAP (zero impatto VO2 Max)
                self.assertEqual(prop_a.sport_type, "cardio_training")
                self.assertEqual(payload_a["sportType"]["sportTypeKey"], "cardio_training")
                hill_groups = [s for s in steps_a if s["type"] == "RepeatGroupDTO"]
                self.assertEqual(len(hill_groups), VOLPE_2_WEEK_CONFIG[week]["a"]["hill_sets"])
                for grp in hill_groups:
                    self.assertEqual(grp["numberOfIterations"], VOLPE_2_WEEK_CONFIG[week]["a"]["hill_reps"])
                    work = grp["workoutSteps"][0]
                    self.assertEqual(work["endCondition"]["conditionTypeKey"], "lap.button")
                    self.assertEqual(work["targetType"]["workoutTargetTypeKey"], "no.target")
            else:
                # SCARICO: strength_training con SLED:FORWARD_DRAG a LAP + transizione 270s + RUN:SPRINT
                self.assertEqual(prop_a.sport_type, "strength_training")
                self.assertEqual(payload_a["sportType"]["sportTypeKey"], "strength_training")
                groups = [s for s in steps_a if s["type"] == "RepeatGroupDTO"]
                self.assertEqual(len(groups), 2)

                self.assertEqual(groups[0]["numberOfIterations"], VOLPE_2_WEEK_CONFIG[week]["a"]["sled_reps"])
                sled_work = groups[0]["workoutSteps"][0]
                self.assertEqual(sled_work["category"], "SLED")
                self.assertEqual(sled_work["exerciseName"], "FORWARD_DRAG")
                self.assertEqual(sled_work["endCondition"]["conditionTypeKey"], "lap.button")
                self.assertNotIn("weightValue", sled_work)

                transition_steps = [
                    s for s in steps_a
                    if s["type"] == "ExecutableStepDTO"
                    and s["stepType"]["stepTypeKey"] == "recovery"
                    and s["endCondition"]["conditionTypeKey"] == "time"
                ]
                self.assertEqual(len(transition_steps), 1)
                self.assertEqual(transition_steps[0]["endConditionValue"], 270.0)

                sprint_work = groups[1]["workoutSteps"][0]
                self.assertEqual(sprint_work["category"], "RUN")
                self.assertEqual(sprint_work["exerciseName"], "SPRINT")
                self.assertEqual(sprint_work["endCondition"]["conditionTypeKey"], "lap.button")

            # Seduta B: running con blocco 200m + recovery 150s + lap.button + blocco 150m
            prop_b = build_volpe_2_workout("B", week)
            payload_b = build_garmin_workout_payload(prop_b)
            steps_b = payload_b["workoutSegments"][0]["workoutSteps"]
            self.assertEqual(prop_b.workout_name, f"Giovedì - Volpe 2 Seduta B (W{week})")
            self.assertEqual(prop_b.sport_type, "running")
            self.assertEqual(payload_b["sportType"]["sportTypeKey"], "running")

            groups_b = [s for s in steps_b if s["type"] == "RepeatGroupDTO"]
            self.assertEqual(len(groups_b), 2)
            self.assertEqual(groups_b[0]["workoutSteps"][0]["endConditionValue"], 200.0)
            self.assertEqual(groups_b[0]["workoutSteps"][0]["preferredEndConditionUnit"]["unitKey"], "meter")
            self.assertEqual(groups_b[1]["workoutSteps"][0]["endConditionValue"], 150.0)
            self.assertEqual(groups_b[1]["workoutSteps"][0]["preferredEndConditionUnit"]["unitKey"], "meter")
            self.assertEqual(groups_b[0]["workoutSteps"][0]["targetType"]["workoutTargetTypeKey"], "pace.zone")
            self.assertEqual(groups_b[1]["workoutSteps"][0]["targetType"]["workoutTargetTypeKey"], "pace.zone")
            rep_200 = [i for i in prop_b.items if i.item_type == "repeat_intervals"][0]
            rep_150 = [i for i in prop_b.items if i.item_type == "repeat_intervals"][1]
            if week % 2 == 1:
                self.assertEqual((rep_200.pace_min_per_km_fast, rep_200.pace_min_per_km_slow), ("3:00", "3:10"))
                self.assertEqual((rep_150.pace_min_per_km_fast, rep_150.pace_min_per_km_slow), ("2:55", "3:05"))
            else:
                self.assertEqual((rep_200.pace_min_per_km_fast, rep_200.pace_min_per_km_slow), ("3:15", "3:25"))
                self.assertEqual((rep_150.pace_min_per_km_fast, rep_150.pace_min_per_km_slow), ("3:10", "3:20"))

            rec_b = [
                s for s in steps_b
                if s["type"] == "ExecutableStepDTO" and s["stepType"]["stepTypeKey"] == "recovery"
            ]
            self.assertEqual(len(rec_b), 2)
            self.assertEqual(rec_b[0]["endCondition"]["conditionTypeKey"], "time")
            self.assertEqual(rec_b[0]["endConditionValue"], 150.0)
            self.assertEqual(rec_b[1]["endCondition"]["conditionTypeKey"], "lap.button")

    def test_detect_coach_seduta_from_name(self):
        self.assertEqual(
            detect_coach_seduta_from_name("Martedì - Volpe 2 Seduta A (W1)"),
            ("VOLPE_2_A", 1),
        )
        self.assertEqual(
            detect_coach_seduta_from_name("Martedì - Volpe 2 Seduta A (W8)"),
            ("VOLPE_2_A", 8),
        )
        self.assertEqual(
            detect_coach_seduta_from_name("Giovedì - Volpe 2 Seduta B (W7)"),
            ("VOLPE_2_B", 7),
        )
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

    def test_apply_plan_week_corsa_10k_and_volpe_2(self):
        fake_mgr = MagicMock()
        fake_mgr.upload_proposal.side_effect = lambda prop, replace_existing=True: {
            "workoutId": 999,
            "workoutName": prop.workout_name,
        }

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            # CORSA_10K W1 ALL -> MAR + DOM
            status, data = self._call_apply({"plan": "CORSA_10K", "week": 1, "seduta": "ALL"})
            self.assertEqual(status, "200 OK")
            self.assertEqual(data["status"], "ok")
            self.assertEqual(
                data["workouts"],
                ["Martedì - Corsa 10K (W1)", "Domenica - Lungo 10K (W1)"],
            )

            # CORSA_10K W2 ALL -> solo DOM
            status_w2, data_w2 = self._call_apply({"plan": "CORSA_10K", "week": 2, "seduta": "ALL"})
            self.assertEqual(status_w2, "200 OK")
            self.assertEqual(data_w2["workouts"], ["Domenica - Lungo 10K (W2)"])

            # CORSA_10K W2 MAR -> coerce a DOM
            status_w2m, data_w2m = self._call_apply({"plan": "CORSA_10K", "week": 2, "seduta": "MAR"})
            self.assertEqual(status_w2m, "200 OK")
            self.assertEqual(data_w2m["workouts"], ["Domenica - Lungo 10K (W2)"])

            # CORSA_10K W10 MAR -> coerce a DOM
            status_w10, data_w10 = self._call_apply({"plan": "CORSA_10K", "week": 10, "seduta": "MAR"})
            self.assertEqual(status_w10, "200 OK")
            self.assertEqual(data_w10["workouts"], ["Domenica - Lungo 10K (W10)"])

            # VOLPE_2 W1 ALL -> A + B
            status_v1, data_v1 = self._call_apply({"plan": "VOLPE_2", "week": 1, "seduta": "ALL"})
            self.assertEqual(status_v1, "200 OK")
            self.assertEqual(
                data_v1["workouts"],
                ["Martedì - Volpe 2 Seduta A (W1)", "Giovedì - Volpe 2 Seduta B (W1)"],
            )

            # VOLPE_2 W2 A
            status_v2, data_v2 = self._call_apply({"plan": "VOLPE_2", "week": 2, "seduta": "A"})
            self.assertEqual(status_v2, "200 OK")
            self.assertEqual(data_v2["workouts"], ["Martedì - Volpe 2 Seduta A (W2)"])

            # VOLPE_2 W6 B
            status_v6, data_v6 = self._call_apply({"plan": "VOLPE_2", "week": 6, "seduta": "B"})
            self.assertEqual(status_v6, "200 OK")
            self.assertEqual(data_v6["workouts"], ["Giovedì - Volpe 2 Seduta B (W6)"])

    def test_upload_proposal_replace_existing_regex_w10_to_w13(self):
        mgr = GarminWorkoutManager()
        fake_client = MagicMock()
        fake_client.upload_workout.return_value = {
            "workoutId": 2001,
            "workoutName": "Domenica - Lungo 10K (W10)",
        }

        existing_workouts = [
            {"workoutId": 109, "workoutName": "Domenica - Lungo 10K (W9)"},
            {"workoutId": 111, "workoutName": "Domenica - Lungo 10K (W11)"},
            {"workoutId": 208, "workoutName": "Martedì - Volpe 2 Seduta A (W8)"},
        ]

        with (
            patch.object(mgr, "connect", return_value=fake_client),
            patch.object(mgr, "find_workouts_by_name", return_value=[]),
            patch.object(mgr, "list_workouts", return_value=existing_workouts),
            patch.object(mgr, "delete_workout") as mock_delete,
        ):
            res = mgr.upload_proposal(build_corsa_10k_workout("DOM", 10), replace_existing=True)

        self.assertEqual(res["workoutId"], 2001)
        self.assertEqual(res["deletedIds"], [109, 111])
        self.assertEqual([c.args[0] for c in mock_delete.call_args_list], [109, 111])

        fake_client.upload_workout.return_value = {
            "workoutId": 2013,
            "workoutName": "Domenica - Lungo 10K (W13)",
        }
        with (
            patch.object(mgr, "connect", return_value=fake_client),
            patch.object(mgr, "find_workouts_by_name", return_value=[]),
            patch.object(mgr, "list_workouts", return_value=existing_workouts),
            patch.object(mgr, "delete_workout") as mock_delete_w13,
        ):
            res_w13 = mgr.upload_proposal(build_corsa_10k_workout("DOM", 13), replace_existing=True)

        self.assertEqual(res_w13["deletedIds"], [109, 111])
        self.assertEqual([c.args[0] for c in mock_delete_w13.call_args_list], [109, 111])

    def test_resolve_plan_schedule_dates_and_sunday_rollover(self):
        import datetime
        from garmin_core.coach_plan import resolve_plan_schedule_dates

        # Lunedì 2026-12-28
        mon = datetime.date(2026, 12, 28)
        self.assertEqual(
            resolve_plan_schedule_dates("PALESTRA", "A", 1, reference_date=mon),
            [("2026-12-28", "Lun 28/12")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("PALESTRA", "B", 1, reference_date=mon),
            [("2026-12-30", "Mer 30/12")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("PALESTRA", "C", 1, reference_date=mon),
            [("2027-01-01", "Ven 01/01")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("CYCLETTE_Z2", "CYCLETTE", 1, reference_date=mon),
            [("2026-12-28", "Lun 28/12"), ("2026-12-30", "Mer 30/12"), ("2027-01-01", "Ven 01/01")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("VOLPE_2", "A", 1, reference_date=mon),
            [("2026-12-29", "Mar 29/12")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("VOLPE_2", "B", 1, reference_date=mon),
            [("2026-12-31", "Gio 31/12")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("VOLPE", "VOLPE", 9, reference_date=mon),
            [("2026-12-29", "Mar 29/12")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("CORSA_10K", "DOM", 2, reference_date=mon),
            [("2027-01-03", "Dom 03/01")],
        )

        # Domenica 2026-12-27: rollover al lunedì successivo (tranne CORSA_10K DOM)
        sun = datetime.date(2026, 12, 27)
        self.assertEqual(
            resolve_plan_schedule_dates("PALESTRA", "A", 1, reference_date=sun),
            [("2026-12-28", "Lun 28/12")],
        )
        self.assertEqual(
            resolve_plan_schedule_dates("CORSA_10K", "DOM", 2, reference_date=sun),
            [("2026-12-27", "Dom 27/12")],
        )

        # week_start_date esplicito
        self.assertEqual(
            resolve_plan_schedule_dates("VOLPE_2", "B", 1, week_start_date="2027-01-06"),
            [("2027-01-07", "Gio 07/01")],
        )

    def test_apply_plan_week_schedules_calendar_and_fail_safe(self):
        fake_mgr = MagicMock()
        id_counter = [100]

        def _fake_upload(prop, replace_existing=True):
            id_counter[0] += 1
            return {"workoutId": id_counter[0], "workoutName": prop.workout_name}

        fake_mgr.upload_proposal.side_effect = _fake_upload

        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            # Default schedule_calendar=True
            status, data = self._call_apply({
                "plan": "PALESTRA",
                "week": 1,
                "seduta": "ALL",
                "week_start_date": "2026-12-28",
            })
            self.assertEqual(status, "200 OK")
            self.assertEqual(len(data["scheduled"]), 3)
            self.assertEqual(
                [(s["workout_id"], s["date"]) for s in data["scheduled"]],
                [(101, "2026-12-28"), (102, "2026-12-30"), (103, "2027-01-01")],
            )
            self.assertIn("Calendario Garmin:", data["message"])

            # schedule_calendar=False
            fake_mgr.schedule_workout.reset_mock()
            status_off, data_off = self._call_apply({
                "plan": "VOLPE_2",
                "week": 1,
                "seduta": "A",
                "schedule_calendar": False,
                "week_start_date": "2026-12-28",
            })
            self.assertEqual(status_off, "200 OK")
            self.assertEqual(data_off["scheduled"], [])
            fake_mgr.schedule_workout.assert_not_called()

            # Fail-safe se schedule_workout fallisce
            fake_mgr.schedule_workout.side_effect = RuntimeError("Calendar API unavailable")
            status_err, data_err = self._call_apply({
                "plan": "VOLPE",
                "week": 9,
                "seduta": "VOLPE",
                "week_start_date": "2026-12-28",
            })
            self.assertEqual(status_err, "200 OK")
            self.assertEqual(len(data_err["workouts"]), 1)
            self.assertEqual(data_err["scheduled"], [])
            self.assertEqual(len(data_err["schedule_warnings"]), 1)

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

    def test_cyclette_z2_config_payload_detect_and_apply(self):
        self.assertEqual(sorted(CYCLETTE_Z2_WEEK_CONFIG.keys()), list(range(1, 14)))
        deload_weeks = [w for w, c in CYCLETTE_Z2_WEEK_CONFIG.items() if c["is_deload"]]
        self.assertEqual(deload_weeks, [5, 9, 12, 13])

        for week in range(1, 14):
            cfg = CYCLETTE_Z2_WEEK_CONFIG[week]
            total_sec = cfg["warmup_sec"] + cfg["main_sec"] + cfg["cooldown_sec"]
            if week in (1, 2):
                self.assertEqual(total_sec, 1200)  # 20'
            elif week in (5, 9, 12, 13):
                self.assertEqual(total_sec, 900)  # 15'
            else:
                self.assertEqual(total_sec, 1500)  # 25'

            prop = build_cyclette_z2_workout(week)
            self.assertEqual(prop.workout_name, f"Cyclette Z2 Post-Palestra (W{week})")
            self.assertEqual(prop.sport_type, "cycling")
            payload = build_garmin_workout_payload(prop)
            self.assertEqual(payload["sportType"]["sportTypeKey"], "cycling")
            steps = payload["workoutSegments"][0]["workoutSteps"]
            self.assertEqual(len(steps), 3)
            expected_zone = 1 if week in (5, 9, 12, 13) else 2
            self.assertEqual(steps[1]["zoneNumber"], expected_zone)

        self.assertEqual(
            detect_coach_seduta_from_name("Cyclette Z2 Post-Palestra (W3)"),
            ("CYCLETTE_Z2", 3),
        )

        fake_mgr = MagicMock()
        fake_mgr.upload_proposal.side_effect = lambda prop, replace_existing=True: {
            "workoutId": 3001,
            "workoutName": prop.workout_name,
        }
        with patch.object(main, "GarminWorkoutManager", return_value=fake_mgr):
            st1, d1 = self._call_apply({"plan": "PALESTRA", "week": 3, "seduta": "CYCLETTE"})
            self.assertEqual(st1, "200 OK")
            self.assertEqual(d1["workouts"], ["Cyclette Z2 Post-Palestra (W3)"])

            st2, d2 = self._call_apply({"plan": "CYCLETTE_Z2", "week": 5, "seduta": "ALL"})
            self.assertEqual(st2, "200 OK")
            self.assertEqual(d2["workouts"], ["Cyclette Z2 Post-Palestra (W5)"])

    def test_volpe_1_legacy_pace_targets_and_sled_unchanged(self):
        # W2 CARICO (3x600m): pace.zone 3:35-3:45 + unità meter
        p_w2 = build_volpe_running_workout(2)
        rep_w2 = next(i for i in p_w2.items if i.item_type == "repeat_intervals")
        self.assertEqual((rep_w2.pace_min_per_km_fast, rep_w2.pace_min_per_km_slow), ("3:35", "3:45"))
        self.assertEqual(rep_w2.hr_zone, 0)
        payload_w2 = build_garmin_workout_payload(p_w2)
        grp_w2 = next(s for s in payload_w2["workoutSegments"][0]["workoutSteps"] if s["type"] == "RepeatGroupDTO")
        self.assertEqual(grp_w2["workoutSteps"][0]["targetType"]["workoutTargetTypeKey"], "pace.zone")
        self.assertEqual(grp_w2["workoutSteps"][0]["preferredEndConditionUnit"]["unitKey"], "meter")

        # W9 SCARICO (4x400m): pace.zone 3:50-4:00 + unità meter
        p_w9 = build_volpe_running_workout(9)
        rep_w9 = next(i for i in p_w9.items if i.item_type == "repeat_intervals")
        self.assertEqual((rep_w9.pace_min_per_km_fast, rep_w9.pace_min_per_km_slow), ("3:50", "4:00"))
        self.assertEqual(rep_w9.hr_zone, 0)
        payload_w9 = build_garmin_workout_payload(p_w9)
        grp_w9 = next(s for s in payload_w9["workoutSegments"][0]["workoutSteps"] if s["type"] == "RepeatGroupDTO")
        self.assertEqual(grp_w9["workoutSteps"][0]["targetType"]["workoutTargetTypeKey"], "pace.zone")
        self.assertEqual(grp_w9["workoutSteps"][0]["preferredEndConditionUnit"]["unitKey"], "meter")

        # W6 e W8 traino: strength_training + LAP con contatore 4 serie
        for w_sled in (6, 8):
            p_sled = build_volpe_running_workout(w_sled)
            self.assertEqual(p_sled.sport_type, "strength_training")
            payload_sled = build_garmin_workout_payload(p_sled)
            sled_grp = [s for s in payload_sled["workoutSegments"][0]["workoutSteps"] if s["type"] == "RepeatGroupDTO"][1]
            self.assertEqual(sled_grp["numberOfIterations"], 4)
            self.assertEqual(sled_grp["workoutSteps"][0]["endCondition"]["conditionTypeKey"], "lap.button")


if __name__ == "__main__":
    unittest.main()
