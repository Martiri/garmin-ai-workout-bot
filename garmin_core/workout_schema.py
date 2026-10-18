"""
Modelli Pydantic e funzioni di formattazione anteprima per gli allenamenti Garmin Connect.
Supporta:
- strength_training (Pesi / Palestra con serie, ripetizioni o secondi, peso kg, recupero, codice esercizio Garmin e note)
- running (Corsa con riscaldamento, intervalli a tempo o distanza, ripetute, zona cardio o passo min/km, recupero e note)
- cardio_training (Cardio Indoor / Tapis Roulant Curvo senza GPS, con fasi singole o ripetute)
"""
from __future__ import annotations

import json
import os
from pathlib import Path
from typing import List, Literal, Optional
from pydantic import BaseModel, Field

DATA_DIR = Path(__file__).resolve().parent.parent / "data"
EXERCISES_JSON_PATH = DATA_DIR / "garmin_exercises.json"


def load_garmin_exercises() -> list[dict]:
    """Carica il dizionario dei 1548 esercizi Garmin."""
    if not EXERCISES_JSON_PATH.exists():
        return []
    with open(EXERCISES_JSON_PATH, "r", encoding="utf-8") as f:
        return json.load(f)


def get_compact_catalog_text() -> str:
    """Restituisce una versione compatta del catalogo dei 1548 esercizi da passare al prompt AI."""
    exercises = load_garmin_exercises()
    lines = ["FORMATO: CODICE_CATEGORIA | CODICE_ESERCIZIO | Nome Italiano (Nome Inglese)"]
    for ex in exercises:
        cat = ex.get("codice_categoria", "")
        code = ex.get("codice_esercizio", "")
        it_name = ex.get("nome_italiano", "")
        en_name = ex.get("nome_inglese", "")
        lines.append(f"{cat} | {code} | {it_name} ({en_name})")
    return "\n".join(lines)


class WorkoutItem(BaseModel):
    """Singolo blocco/esercizio o ripetuta di un allenamento."""
    item_type: Literal["warmup", "exercise_sets", "interval", "repeat_intervals", "recovery", "cooldown"] = Field(
        description=(
            "Tipo di blocco: "
            "'warmup' (riscaldamento singolo), "
            "'exercise_sets' (esercizio di forza/palestra con serie x ripetizioni/secondi + recupero), "
            "'interval' (singola fase di corsa/cardio a tempo o distanza), "
            "'repeat_intervals' (ripetute di corsa/cardio, es. 4x1000m con recupero o 10x 1' forte / 1' piano), "
            "'recovery' (pausa singola a tempo o tasto Lap), "
            "'cooldown' (defaticamento finale)."
        )
    )
    category: str = Field(
        description="Codice categoria Garmin ufficiale (es. 'SQUAT', 'PLANK', 'CURL', 'LEG_CURL', 'WARM_UP'). Stringa vuota '' per pura corsa."
    )
    exercise_name: str = Field(
        description="Codice esercizio Garmin ufficiale (es. 'BARBELL_BACK_SQUAT', 'SIDE_PLANK_LIFT', 'LEG_CURL'). Stringa vuota '' per pura corsa."
    )
    exercise_display_it: str = Field(
        description="Nome italiano leggibile dell'esercizio Garmin (es. 'Squat con bilanciere sulla schiena'). Stringa vuota '' per pura corsa."
    )
    sets: int = Field(
        description="Numero di serie per 'exercise_sets' (es. 4 per 4x6) o numero di ripetute per 'repeat_intervals' (es. 4 per 4x1000m). Usa 1 per step singoli."
    )
    reps: int = Field(
        description="Numero di ripetizioni per serie (es. 6 per 4x6, 12 per 3x12). Metti 0 se l'esercizio è a tempo/secondi o distanza."
    )
    duration_seconds: int = Field(
        description="Durata in secondi della fase o della singola serie isometrica/a tempo (es. 45 per 45s plank, 2700 per 45 min corsa). Metti 0 se è a ripetizioni o distanza."
    )
    distance_meters: float = Field(
        description="Distanza in metri della fase o della ripetuta (es. 1000.0 per 1 km, 2000.0 per 2 km). Metti 0.0 se non è a distanza."
    )
    use_lap_button: bool = Field(
        description="True SOLO se la fase termina alla pressione del tasto Lap sull'orologio invece che a ripetizioni/tempo/distanza, altrimenti False."
    )
    weight_kg: float = Field(
        description="Peso in kg se specificato nella scheda (es. 15.0 per 15 kg, 3.0 per manubri da 3 kg). Metti 0.0 se corpo libero o non specificato."
    )
    rest_seconds: int = Field(
        description="Tempo di recupero in secondi tra le serie o tra le ripetute (es. 60 per 1 min / 60 sec, 120 per 2 min, 180 per 3 min). Metti -1 SOLO se nella scheda non è indicato alcun recupero!"
    )
    rest_use_lap_button: bool = Field(
        description="True se il recupero tra le serie/ripetute termina col tasto Lap, altrimenti False."
    )
    rest_description: str = Field(
        description="Nota per la fase di recupero nelle ripetute di corsa/cardio (es. 'Camminata / Corsa leggerissima'). Stringa vuota '' se non serve."
    )
    hr_zone: int = Field(
        description="Zona di frequenza cardiaca Garmin (1-5). Metti 0 se non c'è target cardio. ATTENZIONE: quando la scheda dice 'Zona 2', qui DEVI mettere 3 (Zona 3 Garmin)!"
    )
    pace_min_per_km_fast: str = Field(
        description="Limite più veloce del passo obiettivo in formato 'MM:SS' al km (es. '5:45' se il range è 5:45-5:50/km). Stringa vuota '' se non previsto."
    )
    pace_min_per_km_slow: str = Field(
        description="Limite più lento del passo obiettivo in formato 'MM:SS' al km (es. '5:50' se il range è 5:45-5:50/km). Stringa vuota '' se non previsto."
    )
    notes: str = Field(
        description="Nota tecnica completa che apparirà sull'orologio Garmin (include SEMPRE testo originale della scheda, serie x rip, indicazioni 'per lato' e consigli d'esecuzione)."
    )


class WorkoutProposal(BaseModel):
    """Rappresenta un intero allenamento strutturato pronto per l'anteprima e l'upload."""
    workout_name: str = Field(description="Nome dell'allenamento da mostrare su Garmin Connect (es. 'Martedì: Forza Gambe').")
    sport_type: Literal["strength_training", "running", "cardio_training"] = Field(
        description=(
            "Tipo di sport Garmin: "
            "'strength_training' per palestra/pesi/forza/corpo libero; "
            "'running' per corsa all'aperto con GPS; "
            "'cardio_training' per tapis roulant / tapis curvo / cardio indoor SENZA GPS."
        )
    )
    description: str = Field(
        default="",
        description="Descrizione sintetica generale dell'allenamento."
    )
    items: List[WorkoutItem] = Field(
        default_factory=list,
        description="Lista ordinata delle fasi / esercizi dell'allenamento."
    )


class AIAnalysisResult(BaseModel):
    """Risposta strutturata restituita da Gemini quando analizza una foto, un testo o una modifica."""
    status: Literal["needs_workout_selection", "needs_missing_info", "ready_for_preview"] = Field(
        description=(
            "'needs_workout_selection': se la foto/testo contiene PIÙ allenamenti/giorni diversi e bisogna prima chiedere all'utente quale singolo giorno vuole estrarre. "
            "'needs_missing_info': se stiamo analizzando un allenamento ma manca il tempo di recupero in uno o più esercizi (o un dato essenziale) e dobbiamo chiederlo all'utente. "
            "'ready_for_preview': se l'allenamento singolo è completo (o abbiamo comunque già preparato la bozza completa) ed è pronto da mostrare in anteprima."
        )
    )
    assistant_message: str = Field(
        description="Messaggio chiaro e amichevole in italiano per l'utente (es. la domanda su quale giorno scegliere, o la domanda sul recupero mancante, o un commento all'anteprima)."
    )
    detected_workout_titles: List[str] = Field(
        default_factory=list,
        description="Se status=='needs_workout_selection', elenco dei nomi dei singoli giorni/allenamenti trovati nella scheda (es. ['Giorno 1: Petto e Tricipiti', 'Giorno 2: Dorso e Bicipiti'])."
    )
    missing_rest_exercises: List[str] = Field(
        default_factory=list,
        description="Elenco degli esercizi per cui non era specificato il tempo di recupero nella scheda."
    )
    workout: Optional[WorkoutProposal] = Field(
        default=None,
        description="La proposta strutturata dell'allenamento (compilata quando status è 'ready_for_preview' o anche come bozza preliminare in 'needs_missing_info')."
    )
    extracted_ocr_text: str = Field(
        default="",
        description="Testo trascritto via OCR dalle immagini (compilato automaticamente dal sistema, lascia vuoto '')."
    )


def _fmt_seconds(sec: Optional[int]) -> str:
    if not sec:
        return "0s"
    if sec % 60 == 0:
        return f"{sec // 60}:00 min" if sec >= 60 else f"{sec}s"
    if sec > 60:
        return f"{sec // 60}m {sec % 60}s"
    return f"{sec}s"


def format_workout_preview(workout: WorkoutProposal) -> str:
    """Formatta l'anteprima leggibile dell'allenamento per Telegram e per la chat Antigravity."""
    sport_labels = {
        "strength_training": "🏋️‍♂️ Forza / Palestra (Strength Training)",
        "running": "🏃‍♂️ Corsa all'aperto (GPS attivo)",
        "cardio_training": "🔥 Cardio Indoor / Tapis Roulant (NO GPS)",
    }
    sport_str = sport_labels.get(workout.sport_type, workout.sport_type)

    lines = [
        f"📋 *ANTEPRIMA ALLENAMENTO GARMIN*",
        f"━━━━━━━━━━━━━━━━━━━━",
        f"🏷 *Nome:* `{workout.workout_name}`",
        f"🎯 *Modalità:* {sport_str}",
    ]
    if workout.description:
        lines.append(f"ℹ️ * Sommario:* _{workout.description}_")
    lines.append("")
    lines.append("🔢 *Fasi ed Esercizi:*")

    for idx, item in enumerate(workout.items, start=1):
        if item.item_type == "warmup":
            dur = "Tasto Lap" if item.use_lap_button else _fmt_seconds(item.duration_seconds)
            ex_info = f" ({item.exercise_display_it or item.exercise_name})" if item.exercise_name else ""
            lines.append(f"\n*{idx}. 🔥 Riscaldamento*{ex_info} — `{dur}`")
            if item.notes:
                lines.append(f"   📝 _{item.notes}_")

        elif item.item_type == "cooldown":
            dur = "Tasto Lap" if item.use_lap_button else _fmt_seconds(item.duration_seconds)
            lines.append(f"\n*{idx}. ❄️ Defaticamento* — `{dur}`")
            if item.notes:
                lines.append(f"   📝 _{item.notes}_")

        elif item.item_type == "recovery":
            dur = "Tasto Lap" if item.use_lap_button else _fmt_seconds(item.duration_seconds)
            lines.append(f"\n*{idx}. ⏸ Recupero / Pausa* — `{dur}`")
            if item.notes:
                lines.append(f"   📝 _{item.notes}_")

        elif item.item_type == "exercise_sets":
            name_it = item.exercise_display_it or item.exercise_name or "Esercizio"
            code_str = f"`{item.category}:{item.exercise_name}`" if item.category and item.exercise_name else f"`{item.category or 'CUSTOM'}`"
            sets = item.sets or 1
            if item.duration_seconds and item.duration_seconds > 0:
                work_str = f"{sets} serie × {_fmt_seconds(item.duration_seconds)}"
            elif item.reps and item.reps > 0:
                work_str = f"{sets} serie × {item.reps} rip."
            else:
                work_str = f"{sets} serie (Tasto Lap)"

            weight_str = f" | ⚖️ *{item.weight_kg:g} kg*" if item.weight_kg and item.weight_kg > 0 else ""
            if item.rest_use_lap_button:
                rest_str = "⏱ Rec: `Tasto Lap`"
            elif item.rest_seconds is not None and item.rest_seconds >= 0:
                rest_str = f"⏱ Rec: `{_fmt_seconds(item.rest_seconds)}`"
            else:
                rest_str = "⚠️ *Rec: DA DEFINIRE*"

            lines.append(f"\n*{idx}. 🏋️ {name_it}* ({code_str})")
            lines.append(f"   🔹 *{work_str}*{weight_str} | {rest_str}")
            if item.notes:
                lines.append(f"   📝 _{item.notes}_")

        elif item.item_type == "interval":
            if item.distance_meters and item.distance_meters > 0:
                dist_km = item.distance_meters / 1000.0
                dur_str = f"{dist_km:g} km ({int(item.distance_meters)} m)"
            elif item.duration_seconds and item.duration_seconds > 0:
                dur_str = _fmt_seconds(item.duration_seconds)
            else:
                dur_str = "Tasto Lap"

            target_parts = []
            if item.hr_zone and item.hr_zone > 0:
                target_parts.append(f"❤️ Zona Cardio Garmin *{item.hr_zone}*")
            if item.pace_min_per_km_fast and item.pace_min_per_km_slow:
                target_parts.append(f"⚡ Passo *{item.pace_min_per_km_fast} - {item.pace_min_per_km_slow}/km*")
            target_str = f" | {' '.join(target_parts)}" if target_parts else ""

            lines.append(f"\n*{idx}. 🏃 Fase Attiva* — `{dur_str}`{target_str}")
            if item.notes:
                lines.append(f"   📝 _{item.notes}_")

        elif item.item_type == "repeat_intervals":
            reps_count = item.sets or 1
            if item.distance_meters and item.distance_meters > 0:
                work_dur = f"{int(item.distance_meters)} m"
            elif item.duration_seconds and item.duration_seconds > 0:
                work_dur = _fmt_seconds(item.duration_seconds)
            else:
                work_dur = "Tasto Lap"

            target_parts = []
            if item.hr_zone and item.hr_zone > 0:
                target_parts.append(f"❤️ Zona {item.hr_zone}")
            if item.pace_min_per_km_fast and item.pace_min_per_km_slow:
                target_parts.append(f"⚡ Passo {item.pace_min_per_km_fast}-{item.pace_min_per_km_slow}/km")
            target_str = f" ({', '.join(target_parts)})" if target_parts else ""

            if item.rest_use_lap_button:
                rest_str = "Tasto Lap"
            elif item.rest_seconds is not None and item.rest_seconds >= 0:
                rest_str = _fmt_seconds(item.rest_seconds)
            else:
                rest_str = "⚠️ DA DEFINIRE"

            lines.append(f"\n*{idx}. 🔁 Ripetute: {reps_count} × {work_dur}*{target_str}")
            lines.append(f"   ⏱ *Recupero tra le ripetute:* `{rest_str}`" + (f" (_{item.rest_description}_)" if item.rest_description else ""))
            if item.notes:
                lines.append(f"   📝 _{item.notes}_")

    lines.append("\n━━━━━━━━━━━━━━━━━━━━")
    return "\n".join(lines)
