import unittest

from garmin_core.ai_parser import validate_and_snap_garmin_exercises
from garmin_core.coach_plan import garmin_json_to_proposal
from garmin_core.garmin_client import build_garmin_workout_payload
from garmin_core.workout_schema import WorkoutItem, WorkoutProposal


class CyclingAndCategoryValidationTest(unittest.TestCase):
    def test_cycling_payload_uses_sport_type_2_and_strips_categories(self):
        proposal = WorkoutProposal(
            workout_name="Base Aerobica Cyclette Z2 W4",
            sport_type="cycling",
            description="Ciclismo indoor in Zona 2",
            items=[
                WorkoutItem(
                    item_type="warmup",
                    duration_seconds=300,
                    hr_zone=1,
                    category="INDOOR_CYCLING",
                    exercise_name="STATIONARY_BIKE",
                    notes="Riscaldamento",
                ),
                WorkoutItem(
                    item_type="interval",
                    duration_seconds=1800,
                    hr_zone=2,
                    category="CYCLING",
                    exercise_name="CYCLING",
                    notes="Zona 2",
                ),
                WorkoutItem(
                    item_type="cooldown",
                    duration_seconds=300,
                    hr_zone=1,
                    category="INDOOR_CYCLING",
                    notes="Defaticamento",
                ),
            ],
        )

        payload = build_garmin_workout_payload(proposal)
        self.assertEqual(payload["sportType"]["sportTypeId"], 2)
        self.assertEqual(payload["sportType"]["sportTypeKey"], "cycling")
        steps = payload["workoutSegments"][0]["workoutSteps"]
        self.assertEqual(len(steps), 3)
        for step in steps:
            self.assertNotIn("category", step)
            self.assertNotIn("exerciseName", step)

    def test_validate_and_snap_clears_cycling_and_invalid_cardio_categories(self):
        cycling_prop = WorkoutProposal(
            workout_name="Cyclette Z2",
            sport_type="cycling",
            items=[
                WorkoutItem(
                    item_type="interval",
                    duration_seconds=1200,
                    category="INDOOR_CYCLING",
                    exercise_name="STATIONARY_BIKE",
                )
            ],
        )
        validate_and_snap_garmin_exercises(cycling_prop)
        self.assertEqual(cycling_prop.items[0].category, "")
        self.assertEqual(cycling_prop.items[0].exercise_name, "")

        cardio_prop = WorkoutProposal(
            workout_name="Cardio Invalid Cat",
            sport_type="cardio_training",
            items=[
                WorkoutItem(
                    item_type="interval",
                    duration_seconds=1200,
                    category="INDOOR_CYCLING",
                    exercise_name="NON_EXISTENT_BIKE",
                    notes="Allenamento generico",
                )
            ],
        )
        validate_and_snap_garmin_exercises(cardio_prop)
        self.assertNotEqual(cardio_prop.items[0].category, "INDOOR_CYCLING")

    def test_cardio_payload_preserves_valid_category_and_omits_invalid(self):
        proposal = WorkoutProposal(
            workout_name="Cardio Mix",
            sport_type="cardio_training",
            items=[
                WorkoutItem(
                    item_type="interval",
                    duration_seconds=600,
                    category="INDOOR_BIKE",
                    exercise_name="STATIONARY_BIKE",
                ),
                WorkoutItem(
                    item_type="cooldown",
                    duration_seconds=300,
                    category="INDOOR_CYCLING",
                    exercise_name="FAKE_EXERCISE",
                ),
            ],
        )
        payload = build_garmin_workout_payload(proposal)
        steps = payload["workoutSegments"][0]["workoutSteps"]
        self.assertEqual(steps[0].get("category"), "INDOOR_BIKE")
        self.assertEqual(steps[0].get("exerciseName"), "STATIONARY_BIKE")
        self.assertNotIn("category", steps[1])
        self.assertNotIn("exerciseName", steps[1])

    def test_garmin_detail_to_proposal_preserves_cycling_sport_type(self):
        detail = {
            "workoutName": "Cyclette Indoor Z2",
            "description": "Scarico",
            "sportType": {"sportTypeId": 2, "sportTypeKey": "cycling", "displayOrder": 2},
            "workoutSegments": [
                {
                    "segmentOrder": 1,
                    "workoutSteps": [
                        {
                            "type": "ExecutableStepDTO",
                            "stepOrder": 1,
                            "stepType": {"stepTypeKey": "interval"},
                            "endCondition": {"conditionTypeKey": "time"},
                            "endConditionValue": 1800,
                            "description": "Z2",
                        }
                    ],
                }
            ],
        }
        prop = garmin_json_to_proposal(detail)
        self.assertEqual(prop.sport_type, "cycling")
        self.assertEqual(len(prop.items), 1)
        self.assertEqual(prop.items[0].duration_seconds, 1800)


if __name__ == "__main__":
    unittest.main()
