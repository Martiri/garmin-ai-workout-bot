"""
Test di verifica per il supporto dei circuiti Garmin, superset,
validazione esercizi Garmin e generazione corretta del payload RepeatGroupDTO.
"""
from __future__ import annotations

import json
import sys
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parent.parent
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from garmin_core.workout_schema import (
    CircuitStation,
    WorkoutItem,
    WorkoutProposal,
    format_workout_preview,
)
from garmin_core.ai_parser import validate_and_snap_garmin_exercises
from garmin_core.garmin_client import build_garmin_workout_payload


def test_circuit_schema_and_snapping():
    stations = [
        CircuitStation(
            category="LEG_RAISE",
            exercise_name="HANGING_LEG_RAISE",
            exercise_display_it="Hanging Leg Raise",
            reps=10,
            rest_seconds=20,
            notes="Gambe tese alla sbarra",
        ),
        CircuitStation(
            category="CRUNCH",
            exercise_name="V_UP",
            exercise_display_it="V-Ups",
            reps=15,
            rest_seconds=20,
            notes="Chiusure a V",
        ),
        CircuitStation(
            category="CRUNCH",
            exercise_name="HOLLOW_ROCK",
            exercise_display_it="Hollow Hold",
            duration_seconds=45,
            rest_seconds=20,
            notes="Barchetta",
        ),
        CircuitStation(
            category="PLANK",
            exercise_name="CROSS_BODY_MOUNTAIN_CLIMBER",
            exercise_display_it="Cross Body Mountain Climber",
            duration_seconds=40,
            rest_seconds=0,
            notes="Ginocchia al gomito opposto",
        ),
    ]

    circuit_item = WorkoutItem(
        item_type="circuit",
        circuit_rounds=3,
        circuit_rest_between_rounds=120,
        circuit_stations=stations,
        notes="Circuito Addominali Pesanti 3 giri",
    )

    proposal = WorkoutProposal(
        workout_name="Mercoledì Addominali Circuito",
        sport_type="strength_training",
        items=[circuit_item],
    )

    # Verifica snapping
    validate_and_snap_garmin_exercises(proposal)
    assert proposal.items[0].circuit_stations[0].category == "LEG_RAISE"
    assert proposal.items[0].circuit_stations[0].exercise_name == "HANGING_LEG_RAISE"
    assert proposal.items[0].circuit_stations[1].exercise_name == "V_UP"
    assert proposal.items[0].circuit_stations[2].exercise_name == "HOLLOW_ROCK"
    assert proposal.items[0].circuit_stations[3].exercise_name == "CROSS_BODY_MOUNTAIN_CLIMBER"

    # Verifica preview text
    preview = format_workout_preview(proposal)
    print("\n--- ANTEPRIMA CIRCUITO ---")
    print(preview)
    assert "3 Giri" in preview
    assert "Hanging Leg Raise" in preview
    assert "Hollow Rock" in preview

    # Verifica generazione payload Garmin Connect
    payload = build_garmin_workout_payload(proposal)
    print("\n--- PAYLOAD GARMIN JSON GENERATO ---")
    print(json.dumps(payload, indent=2))

    assert payload["workoutName"] == "Mercoledì Addominali Circuito"
    assert payload["sportType"]["sportTypeKey"] == "strength_training"
    assert len(payload["workoutSegments"][0]["workoutSteps"]) == 1

    group = payload["workoutSegments"][0]["workoutSteps"][0]
    assert group["type"] == "RepeatGroupDTO"
    assert group["numberOfIterations"] == 3

    steps = group["workoutSteps"]
    # 4 stazioni:
    # 1. Hanging leg raise (interval) + rest 20s
    # 2. V-up (interval) + rest 20s
    # 3. Hollow rock (interval) + rest 20s
    # 4. Cross body mountain climber (interval) (rest_seconds=0, no inter-rest)
    # 5. Round rest 120s
    # Totale steps = 2 + 2 + 2 + 1 + 1 = 8 steps
    assert len(steps) == 8
    assert steps[0]["category"] == "LEG_RAISE"
    assert steps[0]["exerciseName"] == "HANGING_LEG_RAISE"
    assert steps[0]["endCondition"]["conditionTypeKey"] == "reps"
    assert steps[0]["endConditionValue"] == 10.0

    assert steps[1]["stepType"]["stepTypeKey"] == "rest"
    assert steps[1]["endConditionValue"] == 20.0

    assert steps[-1]["stepType"]["stepTypeKey"] == "rest"
    assert steps[-1]["endConditionValue"] == 120.0

    print("\n✅ Test circuito superato con successo!")


def test_ai_parsing_wednesday_circuit():
    from dotenv import load_dotenv
    load_dotenv(PROJECT_ROOT / ".env")
    from garmin_core.ai_parser import GarminAIParser

    wednesday_text = """
    Mercoledì: Corpo Libero e Core Estremo
    1. Trazioni alla sbarra: 4 serie x 8 ripetizioni, recupero 2:00 min
    2. Piegamenti sulle braccia: 4 serie x 15 ripetizioni, recupero 1:30 min
    3. Affondi con manubri: 3 serie x 12 ripetizioni con 14 kg, recupero 90s
    4. Circuito Addominali Pesanti (3 giri, 20s pausa tra esercizi, 2 min di recupero a fine giro):
       - Hanging leg raise: 10 rip
       - V-ups: 15 rip
       - Hollow hold: 45 secondi
       - Mountain climber incrociato: 40 secondi
    """
    print("\n🤖 Avvio test parsing AI su Mercoledì...")
    parser = GarminAIParser()
    result = parser.analyze_input(user_text=wednesday_text)
    print("STATUS:", result.status)
    print("ASSISTANT:", result.assistant_message)
    if result.workout:
        print("WORKOUT JSON:\n", result.workout.model_dump_json(indent=2))
    assert result.status == "ready_for_preview", f"Status inatteso: {result.status} (msg: {result.assistant_message})"
    assert result.workout is not None
    assert len(result.workout.items) >= 4

    # Trova l'item del circuito
    circuit_items = [it for it in result.workout.items if it.item_type == "circuit"]
    assert len(circuit_items) == 1, "Il circuito non è stato riconosciuto come item_type='circuit'!"
    c = circuit_items[0]
    print(f"DEBUG c: rounds={c.circuit_rounds}, rest_rounds={c.circuit_rest_between_rounds}, stations={len(c.circuit_stations)}, notes={c.notes}")
    assert c.circuit_rounds == 3
    assert c.circuit_rest_between_rounds in (120, 120.0)
    assert len(c.circuit_stations) == 4
    station_names = [st.exercise_name for st in c.circuit_stations]
    print(f"Stazioni estratte: {station_names}")
    assert "HANGING_LEG_RAISE" in station_names
    assert "V_UP" in station_names
    assert "HOLLOW_ROCK" in station_names
    assert "CROSS_BODY_MOUNTAIN_CLIMBER" in station_names

    # Genera payload Garmin
    payload = build_garmin_workout_payload(result.workout)
    assert len(payload["workoutSegments"][0]["workoutSteps"]) >= 4
    print("✅ Test AI Parsing su Mercoledì superato con successo!")


def test_ai_parsing_crossfit_cindy():
    from dotenv import load_dotenv
    load_dotenv(PROJECT_ROOT / ".env")
    from garmin_core.ai_parser import GarminAIParser

    cindy_text = """
    WOD Cindy Calisthenics:
    Circuito 5 giri con 60s di recupero alla fine di ogni giro:
    - Pull-ups (trazioni): 5 ripetizioni
    - Push-ups (piegamenti): 10 ripetizioni
    - Air squat: 15 ripetizioni
    """
    print("\n🤖 Avvio test parsing AI su CrossFit Cindy...")
    parser = GarminAIParser()
    result = parser.analyze_input(user_text=cindy_text)
    assert result.workout is not None
    circuit_items = [it for it in result.workout.items if it.item_type == "circuit"]
    assert len(circuit_items) == 1
    c = circuit_items[0]
    assert c.circuit_rounds == 5
    assert c.circuit_rest_between_rounds in (60, 60.0)
    assert len(c.circuit_stations) == 3
    names = [st.exercise_name for st in c.circuit_stations]
    print(f"Stazioni Cindy: {names}")
    assert "PULL_UP" in names
    assert "PUSH_UP" in names
    assert "AIR_SQUAT" in names or "SQUAT" in names

    payload = build_garmin_workout_payload(result.workout)
    assert payload["workoutName"]
    print("✅ Test AI Parsing su CrossFit Cindy superato con successo!")


def test_conversational_modification():
    from dotenv import load_dotenv
    load_dotenv(PROJECT_ROOT / ".env")
    from garmin_core.ai_parser import GarminAIParser

    # Bozza iniziale
    proposal = WorkoutProposal(
        workout_name="Mercoledì: Corpo Libero e Core Estremo",
        sport_type="strength_training",
        items=[
            WorkoutItem(item_type="exercise_sets", category="PULL_UP", exercise_name="PULL_UP", sets=4, reps=8, rest_seconds=120, notes="Trazioni"),
            WorkoutItem(item_type="exercise_sets", category="PUSH_UP", exercise_name="PUSH_UP", sets=4, reps=15, rest_seconds=90, notes="Piegamenti"),
            WorkoutItem(item_type="exercise_sets", category="LUNGE", exercise_name="DUMBBELL_LUNGE", sets=3, reps=12, weight_kg=14.0, rest_seconds=90, notes="Affondi"),
            WorkoutItem(
                item_type="circuit",
                circuit_rounds=3,
                circuit_rest_between_rounds=120,
                circuit_stations=[
                    CircuitStation(category="LEG_RAISE", exercise_name="HANGING_LEG_RAISE", reps=10, rest_seconds=20),
                    CircuitStation(category="SIT_UP", exercise_name="V_UP", reps=15, rest_seconds=20),
                    CircuitStation(category="CRUNCH", exercise_name="HOLLOW_ROCK", duration_seconds=45, rest_seconds=20),
                    CircuitStation(category="PLANK", exercise_name="CROSS_BODY_MOUNTAIN_CLIMBER", duration_seconds=40, rest_seconds=0),
                ]
            ),
        ]
    )

    user_mod = "Metti 90 secondi di recupero alle trazioni invece di 2 minuti, e negli affondi porta le serie a 4 con 16 kg. Inoltre nel circuito addominali fai fare 4 giri invece di 3."
    print("\n🤖 Avvio test modifica conversazionale...")
    parser = GarminAIParser()
    result = parser.analyze_input(user_text=user_mod, current_workout=proposal)
    assert result.status == "ready_for_preview"
    assert result.workout is not None
    assert len(result.workout.items) == 4

    pull_ups = result.workout.items[0]
    assert pull_ups.rest_seconds in (90, 90.0)

    lunges = result.workout.items[2]
    assert lunges.sets == 4
    assert lunges.weight_kg == 16.0

    circ = result.workout.items[3]
    assert circ.circuit_rounds == 4
    assert len(circ.circuit_stations) == 4
    print("ASSISTANT MESSAGE:", result.assistant_message)
    print("✅ Test Modifica Conversazionale superato con successo!")


if __name__ == "__main__":
    import time
    test_circuit_schema_and_snapping()
    test_conversational_modification()
