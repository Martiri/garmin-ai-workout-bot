"""
Client Garmin Connect per convertire un WorkoutProposal nei payload ufficiali Garmin Connect
e caricarli/aggiornarli/eliminarli sull'account dell'utente.
"""
from __future__ import annotations

import logging
import os
from typing import Any, Optional

from garminconnect import Garmin, GarminConnectAuthenticationError

logger = logging.getLogger("garmin_client")
from garminconnect.workout import (
    ConditionType,
    StepType,
    TargetType,
    pace_to_mps,
)

from garmin_core.workout_schema import WorkoutItem, WorkoutProposal, load_garmin_exercises

DEFAULT_TOKEN_STORE = os.path.expanduser("~/.garminconnect")

SPORT_TYPES = {
    "running": {"sportTypeId": 1, "sportTypeKey": "running", "displayOrder": 1},
    "cycling": {"sportTypeId": 2, "sportTypeKey": "cycling", "displayOrder": 2},
    "strength_training": {"sportTypeId": 5, "sportTypeKey": "strength_training", "displayOrder": 5},
    "cardio_training": {"sportTypeId": 6, "sportTypeKey": "cardio_training", "displayOrder": 6},
}

_VALID_GARMIN_CATEGORIES_CACHE: Optional[set[str]] = None


def _get_valid_garmin_categories() -> set[str]:
    """Restituisce l'insieme dei codici categoria ufficiali Garmin (cached)."""
    global _VALID_GARMIN_CATEGORIES_CACHE
    if _VALID_GARMIN_CATEGORIES_CACHE is None:
        _VALID_GARMIN_CATEGORIES_CACHE = {
            e["codice_categoria"].strip().upper()
            for e in load_garmin_exercises()
            if e.get("codice_categoria")
        }
    return _VALID_GARMIN_CATEGORIES_CACHE

STEP_TYPES = {
    "warmup": {"stepTypeId": StepType.WARMUP, "stepTypeKey": "warmup", "displayOrder": 1},
    "cooldown": {"stepTypeId": StepType.COOLDOWN, "stepTypeKey": "cooldown", "displayOrder": 2},
    "interval": {"stepTypeId": StepType.INTERVAL, "stepTypeKey": "interval", "displayOrder": 3},
    "recovery": {"stepTypeId": StepType.RECOVERY, "stepTypeKey": "recovery", "displayOrder": 4},
    "rest": {"stepTypeId": StepType.REST, "stepTypeKey": "rest", "displayOrder": 5},
    "repeat": {"stepTypeId": StepType.REPEAT, "stepTypeKey": "repeat", "displayOrder": 6},
}

CONDITION_TYPES = {
    "lap.button": {"conditionTypeId": ConditionType.LAP_BUTTON, "conditionTypeKey": "lap.button", "displayOrder": 1, "displayable": True},
    "time": {"conditionTypeId": ConditionType.TIME, "conditionTypeKey": "time", "displayOrder": 2, "displayable": True},
    "distance": {"conditionTypeId": ConditionType.DISTANCE, "conditionTypeKey": "distance", "displayOrder": 3, "displayable": True},
    "reps": {"conditionTypeId": ConditionType.REPS, "conditionTypeKey": "reps", "displayOrder": 10, "displayable": True},
}

NO_TARGET = {"workoutTargetTypeId": TargetType.NO_TARGET, "workoutTargetTypeKey": "no.target", "displayOrder": 1}
HR_ZONE_TARGET = {"workoutTargetTypeId": TargetType.HEART_RATE_ZONE, "workoutTargetTypeKey": "heart.rate.zone", "displayOrder": 4}
PACE_ZONE_TARGET = {"workoutTargetTypeId": TargetType.PACE_ZONE, "workoutTargetTypeKey": "pace.zone", "displayOrder": 6}
DISTANCE_UNIT_METER = {"unitId": 1, "unitKey": "meter", "factor": 100.0}


def _parse_pace_str(pace_str: str) -> float:
    """Converte 'MM:SS' al km in metri al secondo (m/s)."""
    parts = pace_str.strip().split(":")
    minutes = int(parts[0])
    seconds = int(parts[1]) if len(parts) > 1 else 0
    return pace_to_mps(minutes, seconds, "km")


def _apply_targets(step_dict: dict[str, Any], item: WorkoutItem) -> None:
    """Applica eventuale Zona Cardio o Passo min/km allo step."""
    if item.pace_min_per_km_fast and item.pace_min_per_km_slow:
        mps_slow = _parse_pace_str(item.pace_min_per_km_slow)
        mps_fast = _parse_pace_str(item.pace_min_per_km_fast)
        step_dict["targetType"] = PACE_ZONE_TARGET
        step_dict["targetValueOne"] = min(mps_slow, mps_fast)
        step_dict["targetValueTwo"] = max(mps_slow, mps_fast)
    elif item.hr_zone and item.hr_zone > 0:
        step_dict["targetType"] = HR_ZONE_TARGET
        step_dict["zoneNumber"] = int(item.hr_zone)
    else:
        step_dict["targetType"] = NO_TARGET


def build_garmin_workout_payload(proposal: WorkoutProposal) -> dict[str, Any]:
    """Costruisce il dizionario JSON pronto per `client.upload_workout(payload)`."""
    sport_info = SPORT_TYPES.get(proposal.sport_type, SPORT_TYPES["strength_training"])
    valid_categories = _get_valid_garmin_categories()
    allow_categories = proposal.sport_type in ("strength_training", "cardio_training")
    steps: list[dict[str, Any]] = []
    step_order = 1
    estimated_secs = 0

    for item in proposal.items:
        if item.item_type in ("warmup", "cooldown", "recovery", "interval"):
            st_key = item.item_type
            step: dict[str, Any] = {
                "type": "ExecutableStepDTO",
                "stepOrder": step_order,
                "stepType": STEP_TYPES[st_key],
                "description": item.notes or "",
            }
            if item.use_lap_button:
                step["endCondition"] = CONDITION_TYPES["lap.button"]
                estimated_secs += 180
            elif item.distance_meters and item.distance_meters > 0:
                step["endCondition"] = CONDITION_TYPES["distance"]
                step["endConditionValue"] = float(item.distance_meters)
                if item.distance_meters < 1000:
                    step["preferredEndConditionUnit"] = DISTANCE_UNIT_METER
                estimated_secs += int(item.distance_meters * 0.36)
            else:
                dur = float(item.duration_seconds if item.duration_seconds and item.duration_seconds > 0 else 300)
                step["endCondition"] = CONDITION_TYPES["time"]
                step["endConditionValue"] = dur
                estimated_secs += int(dur)

            _apply_targets(step, item)

            if allow_categories and item.category:
                cat = item.category.strip().upper()
                if not valid_categories or cat in valid_categories:
                    step["category"] = cat
                    step["exerciseName"] = (item.exercise_name or "").strip().upper()

            steps.append(step)
            step_order += 1

        elif item.item_type == "exercise_sets":
            sets_count = int(item.sets if item.sets and item.sets > 0 else 3)
            group_order = step_order

            # Step di lavoro (ripetizioni o durata in secondi)
            ex_cat = (item.category or "").strip().upper() or "CORE"
            ex_name = (item.exercise_name or "").strip().upper()
            if valid_categories and ex_cat not in valid_categories:
                ex_cat = "CORE"
                ex_name = ""

            work_step: dict[str, Any] = {
                "type": "ExecutableStepDTO",
                "stepOrder": group_order + 1,
                "childStepId": group_order,
                "stepType": STEP_TYPES["interval"],
                "targetType": NO_TARGET,
                "category": ex_cat,
                "exerciseName": ex_name,
                "description": item.notes or "",
            }
            if item.duration_seconds and item.duration_seconds > 0:
                work_step["endCondition"] = CONDITION_TYPES["time"]
                work_step["endConditionValue"] = float(item.duration_seconds)
                estimated_secs += sets_count * int(item.duration_seconds)
            elif item.reps and item.reps > 0:
                work_step["endCondition"] = CONDITION_TYPES["reps"]
                work_step["endConditionValue"] = float(item.reps)
                estimated_secs += sets_count * 45
            else:
                work_step["endCondition"] = CONDITION_TYPES["lap.button"]
                estimated_secs += sets_count * 45

            if item.weight_kg and item.weight_kg > 0:
                work_step["weightValue"] = float(item.weight_kg)
                work_step["weightUnit"] = {"unitId": 8, "unitKey": "kilogram", "factor": 1000.0}

            # Step di recupero tra le serie
            sub_steps: list[dict[str, Any]] = [work_step]
            next_sub_order = group_order + 2

            if item.rest_use_lap_button and item.rest_seconds and item.rest_seconds > 0:
                # 1° step: recupero effettivo a tempo
                rest_sec = float(item.rest_seconds)
                rest_step_timed: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": next_sub_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["rest"],
                    "targetType": NO_TARGET,
                    "endCondition": CONDITION_TYPES["time"],
                    "endConditionValue": rest_sec,
                    "description": item.rest_description or f"Recupero effettivo ({int(rest_sec)}s).",
                }
                sub_steps.append(rest_step_timed)
                next_sub_order += 1
                estimated_secs += sets_count * int(rest_sec)

                # 2° step: attesa posizionamento con pressione Tasto Lap prima di partire con la serie successiva
                rest_step_lap: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": next_sub_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["rest"],
                    "targetType": NO_TARGET,
                    "endCondition": CONDITION_TYPES["lap.button"],
                    "description": "Recupero terminato! Posizionati e premi il tasto LAP quando sei pronto a partire.",
                }
                sub_steps.append(rest_step_lap)
                next_sub_order += 1
                estimated_secs += sets_count * 15
            else:
                rest_step: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": next_sub_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["rest"],
                    "targetType": NO_TARGET,
                }
                if item.rest_use_lap_button:
                    rest_step["endCondition"] = CONDITION_TYPES["lap.button"]
                    estimated_secs += sets_count * 60
                else:
                    rest_sec = float(item.rest_seconds if item.rest_seconds is not None and item.rest_seconds >= 0 else 60)
                    rest_step["endCondition"] = CONDITION_TYPES["time"]
                    rest_step["endConditionValue"] = rest_sec
                    estimated_secs += sets_count * int(rest_sec)

                if item.rest_description:
                    rest_step["description"] = item.rest_description
                sub_steps.append(rest_step)
                next_sub_order += 1

            repeat_group: dict[str, Any] = {
                "type": "RepeatGroupDTO",
                "stepOrder": group_order,
                "stepType": STEP_TYPES["repeat"],
                "numberOfIterations": sets_count,
                "smartRepeat": False,
                "description": item.notes or "",
                "workoutSteps": sub_steps,
            }
            steps.append(repeat_group)
            step_order = next_sub_order

        elif item.item_type == "circuit":
            rounds = int(item.circuit_rounds if item.circuit_rounds and item.circuit_rounds > 0 else 3)
            group_order = step_order
            circuit_steps: list[dict[str, Any]] = []
            curr_sub_order = group_order + 1

            for st_idx, st in enumerate(item.circuit_stations):
                st_cat = (st.category or "").strip().upper() or "CORE"
                st_name = (st.exercise_name or "").strip().upper()
                if valid_categories and st_cat not in valid_categories:
                    st_cat = "CORE"
                    st_name = ""

                st_step: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": curr_sub_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["interval"],
                    "targetType": NO_TARGET,
                    "category": st_cat,
                    "exerciseName": st_name,
                    "description": st.notes or "",
                }
                if st.duration_seconds and st.duration_seconds > 0:
                    st_step["endCondition"] = CONDITION_TYPES["time"]
                    st_step["endConditionValue"] = float(st.duration_seconds)
                    estimated_secs += rounds * int(st.duration_seconds)
                elif st.reps and st.reps > 0:
                    st_step["endCondition"] = CONDITION_TYPES["reps"]
                    st_step["endConditionValue"] = float(st.reps)
                    estimated_secs += rounds * 40
                else:
                    st_step["endCondition"] = CONDITION_TYPES["lap.button"]
                    estimated_secs += rounds * 40

                if st.weight_kg and st.weight_kg > 0:
                    st_step["weightValue"] = float(st.weight_kg)
                    st_step["weightUnit"] = {"unitId": 8, "unitKey": "kilogram", "factor": 1000.0}

                circuit_steps.append(st_step)
                curr_sub_order += 1

                # Se c'è una pausa intermedia specificata tra le stazioni (e non è l'ultima stazione)
                is_last_station = (st_idx == len(item.circuit_stations) - 1)
                if not is_last_station and st.rest_seconds and st.rest_seconds > 0:
                    inter_rest: dict[str, Any] = {
                        "type": "ExecutableStepDTO",
                        "stepOrder": curr_sub_order,
                        "childStepId": group_order,
                        "stepType": STEP_TYPES["rest"],
                        "targetType": NO_TARGET,
                        "endCondition": CONDITION_TYPES["time"],
                        "endConditionValue": float(st.rest_seconds),
                    }
                    circuit_steps.append(inter_rest)
                    curr_sub_order += 1
                    estimated_secs += rounds * int(st.rest_seconds)

            # Recupero a fine giro del circuito
            end_round_rest_sec = float(item.circuit_rest_between_rounds if item.circuit_rest_between_rounds and item.circuit_rest_between_rounds > 0 else 90)
            end_round_step: dict[str, Any] = {
                "type": "ExecutableStepDTO",
                "stepOrder": curr_sub_order,
                "childStepId": group_order,
                "stepType": STEP_TYPES["rest"],
                "targetType": NO_TARGET,
                "endCondition": CONDITION_TYPES["time"],
                "endConditionValue": end_round_rest_sec,
                "description": f"Recupero fine giro ({int(end_round_rest_sec)}s).",
            }
            circuit_steps.append(end_round_step)
            curr_sub_order += 1
            estimated_secs += rounds * int(end_round_rest_sec)

            repeat_group = {
                "type": "RepeatGroupDTO",
                "stepOrder": group_order,
                "stepType": STEP_TYPES["repeat"],
                "numberOfIterations": rounds,
                "smartRepeat": False,
                "description": item.notes or f"Circuito {rounds} giri",
                "workoutSteps": circuit_steps,
            }
            steps.append(repeat_group)
            step_order = curr_sub_order

        elif item.item_type == "repeat_intervals":
            reps_count = int(item.sets if item.sets and item.sets > 0 else 1)
            group_order = step_order

            work_step = {
                "type": "ExecutableStepDTO",
                "stepOrder": group_order + 1,
                "childStepId": group_order,
                "stepType": STEP_TYPES["interval"],
                "description": item.notes or "",
            }
            if item.use_lap_button:
                work_step["endCondition"] = CONDITION_TYPES["lap.button"]
                estimated_secs += reps_count * 120
            elif item.distance_meters and item.distance_meters > 0:
                work_step["endCondition"] = CONDITION_TYPES["distance"]
                work_step["endConditionValue"] = float(item.distance_meters)
                if item.distance_meters < 1000:
                    work_step["preferredEndConditionUnit"] = DISTANCE_UNIT_METER
                estimated_secs += reps_count * int(item.distance_meters * 0.36)
            elif item.duration_seconds and item.duration_seconds > 0:
                work_step["endCondition"] = CONDITION_TYPES["time"]
                work_step["endConditionValue"] = float(item.duration_seconds)
                estimated_secs += reps_count * int(item.duration_seconds)
            else:
                work_step["endCondition"] = CONDITION_TYPES["lap.button"]
                estimated_secs += reps_count * 120

            _apply_targets(work_step, item)

            sub_steps_rep: list[dict[str, Any]] = [work_step]
            next_rep_order = group_order + 2

            if item.rest_use_lap_button and item.rest_seconds and item.rest_seconds > 0:
                # 1° step: recupero effettivo a tempo (con countdown sull'orologio)
                rest_sec = float(item.rest_seconds)
                rec_step_timed: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": next_rep_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["recovery"],
                    "targetType": NO_TARGET,
                    "endCondition": CONDITION_TYPES["time"],
                    "endConditionValue": rest_sec,
                    "description": item.rest_description or "Recupero effettivo a tempo",
                }
                sub_steps_rep.append(rec_step_timed)
                next_rep_order += 1
                estimated_secs += reps_count * int(rest_sec)

                # 2° step: attesa pressione tasto Lap per far partire la ripetuta quando si è pronti
                rec_step_lap: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": next_rep_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["recovery"],
                    "targetType": NO_TARGET,
                    "endCondition": CONDITION_TYPES["lap.button"],
                    "description": "Recupero terminato! Posizionati e premi il tasto LAP quando sei pronto per la ripetuta successiva.",
                }
                sub_steps_rep.append(rec_step_lap)
                next_rep_order += 1
                estimated_secs += reps_count * 15
            else:
                rec_step: dict[str, Any] = {
                    "type": "ExecutableStepDTO",
                    "stepOrder": next_rep_order,
                    "childStepId": group_order,
                    "stepType": STEP_TYPES["recovery"],
                    "targetType": NO_TARGET,
                    "description": item.rest_description or "Recupero",
                }
                if item.rest_use_lap_button:
                    rec_step["endCondition"] = CONDITION_TYPES["lap.button"]
                    estimated_secs += reps_count * 60
                else:
                    rest_sec = float(item.rest_seconds if item.rest_seconds is not None and item.rest_seconds >= 0 else 60)
                    rec_step["endCondition"] = CONDITION_TYPES["time"]
                    rec_step["endConditionValue"] = rest_sec
                    estimated_secs += reps_count * int(rest_sec)
                sub_steps_rep.append(rec_step)
                next_rep_order += 1

            repeat_group = {
                "type": "RepeatGroupDTO",
                "stepOrder": group_order,
                "stepType": STEP_TYPES["repeat"],
                "numberOfIterations": reps_count,
                "smartRepeat": False,
                "workoutSteps": sub_steps_rep,
            }
            steps.append(repeat_group)
            step_order = next_rep_order

    return {
        "workoutName": proposal.workout_name,
        "description": proposal.description or "",
        "sportType": sport_info,
        "estimatedDurationInSecs": max(estimated_secs, 600),
        "workoutSegments": [
            {
                "segmentOrder": 1,
                "sportType": sport_info,
                "workoutSteps": steps,
            }
        ],
    }


class GarminWorkoutManager:
    """Gestore connessione e operazioni sugli allenamenti Garmin Connect."""

    def __init__(self, token_store: str = DEFAULT_TOKEN_STORE, token_b64: Optional[str] = None):
        self.token_store = token_store
        self.token_b64 = token_b64 or os.environ.get("GARMIN_TOKENS_B64", "").strip()
        self._client: Optional[Garmin] = None

    def connect(self) -> Garmin:
        if self._client is None:
            import base64
            import tempfile
            from garmin_core.token_storage import (
                DEFAULT_LOCAL_PATH,
                fetch_from_gist,
                get_gist_config,
                save_to_gist,
            )

            email = os.environ.get("GARMIN_EMAIL", "").strip() or None
            password = os.environ.get("GARMIN_PASSWORD", "").strip() or None
            client = Garmin(email=email, password=password)

            gist_id, gh_token = get_gist_config()
            temp_dir = tempfile.mkdtemp(prefix="garmin_token_")
            token_file = os.path.join(temp_dir, "garmin_tokens.json")
            initial_content: Optional[str] = None
            loaded = False

            # 1. Priorità: Cloud Storage via Private GitHub Gist (sempre fresco e sincronizzato)
            if gist_id and gh_token:
                gist_content = fetch_from_gist(gist_id, gh_token)
                if gist_content:
                    try:
                        with open(token_file, "w", encoding="utf-8") as f:
                            f.write(gist_content)
                        client.login(tokenstore=temp_dir)
                        initial_content = gist_content
                        loaded = True
                    except Exception as e:
                        logger.warning(f"Login tramite Gist non riuscito: {e}")

            # 2. Se non caricato via Gist, prova con GARMIN_TOKENS_B64
            if not loaded and self.token_b64:
                try:
                    raw_json = base64.b64decode(self.token_b64).decode("utf-8")
                    with open(token_file, "w", encoding="utf-8") as f:
                        f.write(raw_json)
                    client.login(tokenstore=temp_dir)
                    initial_content = raw_json
                    loaded = True
                except Exception as e:
                    logger.warning(f"Login tramite GARMIN_TOKENS_B64 non riuscito: {e}")

            # 3. Se non caricato, prova con token locale su disco (~/.garminconnect/garmin_tokens.json)
            if not loaded:
                if DEFAULT_LOCAL_PATH.exists():
                    try:
                        initial_content = DEFAULT_LOCAL_PATH.read_text(encoding="utf-8")
                        with open(token_file, "w", encoding="utf-8") as f:
                            f.write(initial_content)
                        client.login(tokenstore=temp_dir)
                        loaded = True
                        # Auto-riparazione: se Gist non era aggiornato ma il file locale funziona, sincronizza subito!
                        if gist_id and gh_token:
                            save_to_gist(gist_id, gh_token, initial_content)
                            logger.info("Token locali sincronizzati con successo sul Private Gist.")
                    except Exception as e_loc:
                        logger.warning(f"Login tramite DEFAULT_LOCAL_PATH non riuscito: {e_loc}")
                elif self.token_store and os.path.exists(self.token_store):
                    try:
                        client.login(tokenstore=self.token_store)
                        loaded = True
                    except Exception as e_ts:
                        logger.warning(f"Login tramite token_store non riuscito: {e_ts}")
                elif email and password:
                    try:
                        client.login()
                        loaded = True
                    except Exception as e_pw:
                        logger.warning(f"Login tramite credenziali non riuscito: {e_pw}")

            if not loaded or not getattr(client.client, "is_authenticated", False):
                err_msg = (
                    "Autenticazione Garmin Connect non attiva. "
                    "I token di accesso risultano scaduti o non sincronizzati."
                )
                logger.error(err_msg)
                raise GarminConnectAuthenticationError(err_msg)

            # Persistenza automatica se i token sono stati rinnovati durante la sessione
            try:
                client.client.dump(temp_dir)
                if os.path.exists(token_file):
                    new_content = open(token_file, "r", encoding="utf-8").read()
                    if initial_content != new_content:
                        if gist_id and gh_token:
                            save_to_gist(gist_id, gh_token, new_content)
                        if DEFAULT_LOCAL_PATH.parent.exists():
                            DEFAULT_LOCAL_PATH.write_text(new_content, encoding="utf-8")
                            DEFAULT_LOCAL_PATH.chmod(0o600)
            except Exception as e_p:
                logger.debug(f"Persistenza token aggiornati: {e_p}")

            self._client = client
        return self._client

    def get_user_name(self) -> str:
        client = self.connect()
        return client.get_full_name() or "Utente Garmin"

    def list_workouts(self, limit: int = 20) -> list[dict[str, Any]]:
        client = self.connect()
        try:
            workouts = client.get_workouts(
                limit=max(limit * 2, 50),
                my_workouts_only=True,
                include_atp=False,
            ) or []
        except TypeError:
            workouts = client.get_workouts() or []

        # Filtra eventuali allenamenti "fantasma" di vecchi piani Garmin Coach / ATP eliminati dall'app
        real_workouts = [
            w for w in workouts
            if not w.get("atpPlanId")
            and not w.get("trainingPlanId")
            and "ATP" not in (w.get("specializedWorkoutCategories") or [])
        ]
        return real_workouts[:limit]

    def find_workouts_by_name(self, workout_name: str) -> list[dict[str, Any]]:
        """Restituisce gli allenamenti esistenti con lo stesso identico nome (case-insensitive)."""
        workouts = self.list_workouts(limit=50)
        target = workout_name.strip().lower()
        return [
            w for w in workouts
            if (w.get("workoutName") or "").strip().lower() == target
        ]

    def get_workout_detail(self, workout_id: int | str) -> dict[str, Any]:
        """Recupera i dettagli completi di un singolo allenamento da Garmin Connect."""
        client = self.connect()
        return client.get_workout_by_id(int(workout_id))

    def delete_workout(self, workout_id: int | str) -> None:
        client = self.connect()
        client.delete_workout(str(workout_id))

    def schedule_workout(self, workout_id: int | str, date_str: str) -> dict[str, Any]:
        """Pianifica un allenamento sul calendario Garmin Connect per la data YYYY-MM-DD."""
        client = self.connect()
        return client.schedule_workout(workout_id, date_str)

    def upload_proposal(
        self,
        proposal: WorkoutProposal,
        replace_existing: bool = False,
    ) -> dict[str, Any]:
        """
        Carica il WorkoutProposal su Garmin Connect.
        Se `replace_existing=True`, elimina prima eventuali allenamenti con lo stesso nome
        (o della stessa Seduta A/B/C se si sta cambiando settimana W1..W8).
        """
        import re
        client = self.connect()
        deleted_ids = []
        if replace_existing:
            existing = self.find_workouts_by_name(proposal.workout_name)
            # Se il nome è del tipo "Lunedì - Seduta A (W2)" o "Domenica - Lungo 10K (W10)", cerchiamo anche eventuali vecchie settimane
            base_prefix_match = re.match(r"^(.+?)\s*\(W(?:1[0-3]|[1-9])\)\s*$", proposal.workout_name.strip(), re.IGNORECASE)
            if base_prefix_match:
                base_prefix = base_prefix_match.group(1).strip().lower()
                all_w = self.list_workouts(limit=50)
                for w in all_w:
                    w_name = (w.get("workoutName") or "").strip().lower()
                    if w_name.startswith(base_prefix) and w not in existing:
                        existing.append(w)

            for w in existing:
                w_id = w.get("workoutId")
                if w_id:
                    self.delete_workout(w_id)
                    deleted_ids.append(w_id)

        payload = build_garmin_workout_payload(proposal)
        res = client.upload_workout(payload)
        return {
            "workoutId": res.get("workoutId"),
            "workoutName": res.get("workoutName", proposal.workout_name),
            "deletedIds": deleted_ids,
        }

