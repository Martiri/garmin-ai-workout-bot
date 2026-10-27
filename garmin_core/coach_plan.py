"""
Modulo dedicato al programma di 8 settimane (W1-W8) del preparatore atletico
(Seduta A - Lunedì, Seduta B - Mercoledì, Seduta C - Venerdì) e alla conversione
di qualsiasi allenamento Garmin Connect esistente in un WorkoutProposal modificabile.
"""
from __future__ import annotations

import re
from typing import Any, Literal, Optional

from garmin_core.workout_schema import (
    CircuitStation,
    WorkoutItem,
    WorkoutProposal,
)

# Configurazione delle 8 settimane (dal foglio Sintesi, Progressione e Sedute A/B/C)
WEEK_CONFIG: dict[int, dict[str, Any]] = {
    1: {
        "label": "W1 - Carico Introduttivo",
        "short": "W1 Carico (2×12-15 RPE 5)",
        "type": "CARICO introduttivo",
        "sets": 2,
        "reps": 15,
        "dose_str": "2×12–15 | RPE 5 (4–5 RIR)",
        "is_deload": False,
        "core_sets": 2,
        "core_reps": 10,
        "core_dose_str": "2×5 respiri + 2×5/lato",
    },
    2: {
        "label": "W2 - Scarico",
        "short": "W2 Scarico (1-2×15 RPE 4-5)",
        "type": "SCARICO (-30/40%)",
        "sets": 2,
        "reps": 12,
        "dose_str": "1–2×12–15 | RPE 4–5 (Scarico: se stanco fai 1 serie)",
        "is_deload": True,
        "core_sets": 3,
        "core_reps": 10,
        "core_dose_str": "2–3×(5 respiri + 5/lato) + mobilità dolce",
    },
    3: {
        "label": "W3 - Carico Consolidamento",
        "short": "W3 Carico (2×15 RPE 5-6)",
        "type": "CARICO consolidamento",
        "sets": 2,
        "reps": 15,
        "dose_str": "2×12–15 | RPE 5–6 (≥4 RIR; 3 serie solo se ben tollerato)",
        "is_deload": False,
        "core_sets": 2,
        "core_reps": 12,
        "core_dose_str": "2×5 respiri + 2×6/lato",
    },
    4: {
        "label": "W4 - Scarico",
        "short": "W4 Scarico (1-2×15 RPE 4-5)",
        "type": "SCARICO (-30/40%)",
        "sets": 2,
        "reps": 12,
        "dose_str": "1–2×12–15 | RPE 4–5 (Scarico: dissipare fatica)",
        "is_deload": True,
        "core_sets": 3,
        "core_reps": 12,
        "core_dose_str": "2–3×(5 respiri + 6/lato) + mobilità dolce",
    },
    5: {
        "label": "W5 - Carico Progressivo",
        "short": "W5 Carico (3×12 RPE 6)",
        "type": "CARICO adattamento",
        "sets": 3,
        "reps": 12,
        "dose_str": "3×12 | RPE 6 (≥3–4 RIR sui movimenti approvati)",
        "is_deload": False,
        "core_sets": 3,
        "core_reps": 12,
        "core_dose_str": "2×5 respiri + 2–3×6/lato",
    },
    6: {
        "label": "W6 - Settimana Intermedia",
        "short": "W6 Intermedia (2×15 RPE 5-6)",
        "type": "INTERMEDIA (75-85% di W5)",
        "sets": 2,
        "reps": 15,
        "dose_str": "2×12–15 | RPE 5–6 (Consolidamento senza picco)",
        "is_deload": False,
        "core_sets": 2,
        "core_reps": 12,
        "core_dose_str": "2×5 respiri + 2×6/lato (Core curato)",
    },
    7: {
        "label": "W7 - Carico Principale",
        "short": "W7 Carico (3×12 RPE 6-7)",
        "type": "CARICO submassimale",
        "sets": 3,
        "reps": 12,
        "dose_str": "3×10–12 | RPE 6–7 max (≥3 RIR, solo se W5/W6 ben tollerate)",
        "is_deload": False,
        "core_sets": 3,
        "core_reps": 12,
        "core_dose_str": "2×5 respiri + 3×6/lato (solo se facile)",
    },
    8: {
        "label": "W8 - Scarico e Rivalutazione",
        "short": "W8 Scarico (1-2×15 RPE 4-5)",
        "type": "SCARICO (50-60% di W7)",
        "sets": 2,
        "reps": 12,
        "dose_str": "1–2×12–15 | RPE 4–5 (Scarico finale e rivalutazione)",
        "is_deload": True,
        "core_sets": 3,
        "core_reps": 12,
        "core_dose_str": "2–3×(5 respiri + 6/lato) + focus mobilità",
    },
}


SEDUTA_META: dict[str, dict[str, Any]] = {
    "A": {
        "day": "Lunedì",
        "title_prefix": "Lunedì - Seduta A",
        "subtitle": "Full body: Familiarizzazione, macchine e controllo tecnico",
        "exercises": [
            {
                "num": 1,
                "name": "Leg extension induzione diretta alla macchina",
                "scopo": "Arti inferiori: quadricipite a basso carico",
                "exec": "Sedile regolato; escursione tollerata. Se il supporto del piede o la posizione provocano sintomi, sospendere.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "CRUNCH",
                "exercise_name": "LEG_EXTENSIONS",
            },
            {
                "num": 2,
                "name": "Rematore con petto supportato: T-Bar",
                "scopo": "Trazione orizzontale; controllo scapolare",
                "exec": "Presa neutra e ROM confortevole. Evitare compensi del tronco. Stop con dolore, scivolamento o instabilità; no trazioni appese, dips o overhead forzato.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "ROW",
                "exercise_name": "T_BAR_ROW",
            },
            {
                "num": 3,
                "name": "Chest press presa neutra 45°",
                "scopo": "Spinta orizzontale controllata",
                "exec": "Presa neutra e ROM confortevole. Stop con dolore, sensazione di scivolamento o instabilità; no trazioni appese, dips o overhead forzato.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "BENCH_PRESS",
                "exercise_name": "NEUTRAL_GRIP_DUMBBELL_INCLINE_BENCH_PRESS",
            },
            {
                "num": 4,
                "name": "Abduzione anca alla macchina",
                "scopo": "Glutei/controllo dell'anca",
                "exec": "Range medio e senza inclinare il tronco; niente carichi elevati.",
                "rest": 60,
                "rest_label": "60 s",
                "category": "HIP_STABILITY",
                "exercise_name": "STANDING_HIP_ABDUCTION",
            },
            {
                "num": 5,
                "name": "Leg curl seduto – condizionato",
                "scopo": "Flessori del ginocchio; catena posteriore",
                "exec": "Solo con valutazione/clearance e senza dolore prossimale. Se compare fastidio: interrompere; non sostituire autonomamente con sprint o stretching aggressivo.",
                "rest": 90,
                "rest_label": "75–90 s",
                "category": "LEG_CURL",
                "exercise_name": "LEG_CURL",
            },
        ],
        "core": {
            "name": "Brace supino + scivolamento tallone (Heel Slide)",
            "scopo": "Core in colonna neutra",
            "exec": "Brace supino (espirare e attivare delicatamente l'addome senza spingere con forza la schiena sul pavimento) + Heel slide supino (un tallone scivola in avanti e ritorna). Mantenere respirazione fluida e colonna neutra. Interrompere se il bacino si muove o compare blocco/dolore.",
            "rest": 45,
            "rest_label": "30–45 s",
            "category": "HIP_STABILITY",
            "exercise_name": "DEAD_BUG",
        },
    },
    "B": {
        "day": "Mercoledì",
        "title_prefix": "Mercoledì - Seduta B",
        "subtitle": "Full body: Lavoro stabile e ripetibile, nessun esercizio esplosivo",
        "exercises": [
            {
                "num": 1,
                "name": "Leg extension alla macchina: doppio arto",
                "scopo": "Arti inferiori; gesto stabile",
                "exec": "Alternativa controllata al lavoro di squat, da usare solo se indolore.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "CRUNCH",
                "exercise_name": "LEG_EXTENSIONS",
            },
            {
                "num": 2,
                "name": "Lat machine presa neutra",
                "scopo": "Trazione verticale senza sospensione",
                "exec": "Presa neutra e ROM confortevole. Non portare la barra dietro la testa. Stop con dolore, scivolamento o instabilità; no trazioni appese, dips o overhead forzato.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "PULL_UP",
                "exercise_name": "LAT_PULLDOWN",
            },
            {
                "num": 3,
                "name": "Leg curl seduto – condizionato",
                "scopo": "Flessori del ginocchio",
                "exec": "Solo con valutazione/clearance e senza dolore prossimale. Se compare fastidio: interrompere; non sostituire autonomamente con sprint o stretching aggressivo.",
                "rest": 90,
                "rest_label": "75–90 s",
                "category": "LEG_CURL",
                "exercise_name": "LEG_CURL",
            },
            {
                "num": 4,
                "name": "Chest press presa neutra",
                "scopo": "Spinta orizzontale",
                "exec": "Presa neutra e ROM confortevole. Stop con dolore, sensazione di scivolamento o instabilità; no trazioni appese, dips o overhead forzato.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "BENCH_PRESS",
                "exercise_name": "NEUTRAL_GRIP_DUMBBELL_BENCH_PRESS",
            },
            {
                "num": 5,
                "name": "Adduzione anca alla macchina",
                "scopo": "Controllo muscolare dell'anca",
                "exec": "Range medio, bacino stabile; scegliere un solo verso o alternarli senza allungare la seduta.",
                "rest": 60,
                "rest_label": "60 s",
                "category": "HIP_STABILITY",
                "exercise_name": "STANDING_ADDUCTION",
            },
        ],
        "core": {
            "name": "Brace supino + heel slide",
            "scopo": "Resistenza del tronco in neutro",
            "exec": "Brace supino (espirare e attivare delicatamente l'addome) + Heel slide supino (un tallone scivola in avanti e ritorna). Solo senza dolore; mantenere respirazione fluida e colonna neutra. Interrompere se il bacino ruota o compare blocco/dolore.",
            "rest": 45,
            "rest_label": "30–45 s",
            "category": "HIP_STABILITY",
            "exercise_name": "DEAD_BUG",
        },
    },
    "C": {
        "day": "Venerdì",
        "title_prefix": "Venerdì - Seduta C",
        "subtitle": "Full body e controllo: Richiamo di base senza picchi di fatica",
        "exercises": [
            {
                "num": 1,
                "name": "Leg extension alla macchina: biarticolare",
                "scopo": "Richiamo arto inferiore",
                "exec": "Tenere bacino aderente allo schienale; controllo dell'intera escursione.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "CRUNCH",
                "exercise_name": "LEG_EXTENSIONS",
            },
            {
                "num": 2,
                "name": "Leg curl seduto – condizionato",
                "scopo": "Richiamo flessori del ginocchio",
                "exec": "Solo con valutazione/clearance e senza dolore prossimale. Se compare fastidio: interrompere; non sostituire autonomamente con sprint o stretching aggressivo.",
                "rest": 90,
                "rest_label": "75–90 s",
                "category": "LEG_CURL",
                "exercise_name": "LEG_CURL",
            },
            {
                "num": 3,
                "name": "Rematore con petto supportato: T bar row machine presa larga",
                "scopo": "Trazione orizzontale",
                "exec": "Mantenere il petto sul supporto; presa neutra e ROM confortevole. Stop con dolore, sensazione di scivolamento o instabilità; no trazioni appese, dips o overhead forzato.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "ROW",
                "exercise_name": "T_BAR_ROW",
            },
            {
                "num": 4,
                "name": "Chest press presa neutra 45°",
                "scopo": "Spinta orizzontale",
                "exec": "Presa neutra e ROM confortevole. Stop con dolore, sensazione di scivolamento o instabilità; no trazioni appese, dips o overhead forzato.",
                "rest": 75,
                "rest_label": "60–90 s",
                "category": "BENCH_PRESS",
                "exercise_name": "NEUTRAL_GRIP_DUMBBELL_INCLINE_BENCH_PRESS",
            },
            {
                "num": 5,
                "name": "Abduzione anca alla macchina",
                "scopo": "Stabilità/controllo anca",
                "exec": "Controllare la fase di ritorno; evitare compensi del tronco.",
                "rest": 60,
                "rest_label": "60 s",
                "category": "HIP_STABILITY",
                "exercise_name": "STANDING_HIP_ABDUCTION",
            },
        ],
        "core": {
            "name": "Respirazione + brace supino + heel slide",
            "scopo": "Controllo lombopelvico senza movimento forzato",
            "exec": "Brace supino (espirare e attivare delicatamente l'addome) + Heel slide (scivolamento tallone). Solo senza dolore; mantenere respirazione fluida e colonna neutra. Non eseguire crunch, sit-up o torsioni caricate in questa fase.",
            "rest": 45,
            "rest_label": "30–45 s",
            "category": "HIP_STABILITY",
            "exercise_name": "DEAD_BUG",
        },
    },
}


def _make_empty_item(**kwargs: Any) -> WorkoutItem:
    defaults: dict[str, Any] = {
        "item_type": "exercise_sets",
        "sets": 0,
        "reps": 0,
        "duration_seconds": 0,
        "distance_meters": 0,
        "use_lap_button": False,
        "rest_seconds": 0,
        "rest_use_lap_button": False,
        "rest_description": "",
        "category": "",
        "exercise_name": "",
        "weight_kg": 0.0,
        "hr_zone": 0,
        "pace_min_per_km_slow": "",
        "pace_min_per_km_fast": "",
        "notes": "",
        "circuit_rounds": 0,
        "circuit_rest_between_rounds": 0,
        "circuit_stations": [],
    }
    defaults.update(kwargs)
    return WorkoutItem(**defaults)


def build_coach_workout(seduta: str, week: int = 1) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal completo per la Seduta A (Lunedì), B (Mercoledì) o C (Venerdì)
    nella settimana specificata (W1..W8), includendo:
    1. Riscaldamento Generale (dal foglio Mobilita e Core)
    2. Mobilità Generale (dal foglio Mobilita e Core)
    3. Mobilità Specifica caviglia, anca, colonna (dal foglio Mobilita e Core)
    4. Esercizi di Forza (con Nome + Scopo + Dose della settimana + Esecuzione nelle note e Recupero)
    5. Core / Defaticamento finale (Brace supino + Heel Slide dal foglio Mobilita e Core)
    """
    s_key = seduta.strip().upper()
    if s_key not in SEDUTA_META:
        s_key = "A"
    w_num = max(1, min(8, int(week)))

    s_info = SEDUTA_META[s_key]
    w_info = WEEK_CONFIG[w_num]
    is_deload = bool(w_info["is_deload"])

    # Nelle settimane di scarico (W2, W4, W8) il foglio "Mobilita e Core" prescrive:
    # "aggiungere 3-5 minuti di mobilità dolce e 2-3 minuti di core tecnico; ridurre le serie di forza."
    mob_gen_sec = 360 if is_deload else 300
    mob_spec_sec = 600 if is_deload else 420
    deload_banner = " [SCARICO: +mobilità dolce, qualità prima del volume]" if is_deload else ""

    items: list[WorkoutItem] = [
        # 1. Riscaldamento Generale (4-5 min)
        _make_empty_item(
            item_type="warmup",
            duration_seconds=300,
            category="INDOOR_BIKE",
            exercise_name="STATIONARY_BIKE",
            notes=(
                "RISCALDAMENTO GENERALE (4–5 min facili) | "
                "Esecuzione: Ergometro braccia oppure cyclette SOLO se caviglia completamente indolore. "
                "Scopo: Aumentare gradualmente temperatura corporea senza compensare con dolore o zoppia."
            ),
        ),
        # 2. Mobilità Generale (4-5 min, o 6 min in scarico)
        _make_empty_item(
            item_type="warmup",
            duration_seconds=mob_gen_sec,
            category="SHRUG",
            exercise_name="SCAPULAR_RETRACTION",
            notes=(
                f"MOBILITÀ GENERALE ({mob_gen_sec // 60} min){deload_banner} | "
                "1) Respirazione diaframmatica supina: 4–5 respiri lenti (rilassamento e consapevolezza tronco, nessun trattenimento) | "
                "2) Mobilità controllata di anche da seduto o in appoggio: 1×6–8 per lato (movimento d'anca a range medio senza compensi lombari) | "
                "3) Scapole e spalle: retrazione/protrazione leggera 1×8–10 (preparare cintura scapolare; no overhead forzato o circonduzioni ampie dolorose)."
            ),
        ),
        # 3. Mobilità Specifica (6-8 min, o 10 min in scarico)
        _make_empty_item(
            item_type="warmup",
            duration_seconds=mob_spec_sec,
            category="WARM_UP",
            exercise_name="STRETCH_LUNGING_HIP_FLEXOR",
            notes=(
                f"MOBILITÀ SPECIFICA ({mob_spec_sec // 60} min - Caviglia, Anca, Colonna) | "
                "1) Caviglia: Pompaggi in flesso-estensione da seduto (2×10–15, mobilità sagittale protetta, no inversione/eversione forzata) "
                "+ Dorsiflessione al muro knee-to-wall (2×6–8 escursione breve, tallone a terra solo se indolore) | "
                "2) Anca: Allungamento flessori anca in appoggio stabile (2×15–20s per lato, bacino neutro senza inarcare la schiena) | "
                "3) Colonna: Respirazione e set neutro del bacino supino (2×5 respiri, controllo lombopelvico senza fine corsa)."
            ),
        ),
    ]

    # 4. Esercizi principali del blocco Forza
    for ex in s_info["exercises"]:
        note_str = (
            f"{ex['num']}. {ex['name']} ({w_info['dose_str']}) | "
            f"Scopo: {ex['scopo']} | "
            f"Esecuzione: {ex['exec']}"
        )
        items.append(
            _make_empty_item(
                item_type="exercise_sets",
                sets=w_info["sets"],
                reps=w_info["reps"],
                rest_seconds=ex["rest"],
                rest_description=f"Recupero tecnico ({ex['rest_label']}).",
                category=ex["category"],
                exercise_name=ex["exercise_name"],
                notes=note_str,
            )
        )

    # 5. Blocco Core / Defaticamento (6-8 min)
    core_ex = s_info["core"]
    core_note = (
        f"6. CORE / DEFATICAMENTO: {core_ex['name']} ({w_info['core_dose_str']}) | "
        f"Scopo: {core_ex['scopo']} | "
        f"Esecuzione: {core_ex['exec']}"
    )
    items.append(
        _make_empty_item(
            item_type="exercise_sets",
            sets=w_info["core_sets"],
            reps=w_info["core_reps"],
            rest_seconds=core_ex["rest"],
            rest_description=f"Recupero core ({core_ex['rest_label']}).",
            category=core_ex["category"],
            exercise_name=core_ex["exercise_name"],
            notes=core_note,
        )
    )

    workout_name = f"{s_info['title_prefix']} (W{w_num})"
    description = (
        f"Scheda Preparatore - {s_info['title_prefix']} | {w_info['label']} ({w_info['dose_str']}). "
        f"{s_info['subtitle']}. Durata target: 50-58 min."
    )

    return WorkoutProposal(
        workout_name=workout_name,
        sport_type="strength_training",
        description=description,
        items=items,
    )


def detect_coach_seduta_from_name(workout_name: str) -> Optional[tuple[str, int]]:
    """
    Rileva se il nome di un allenamento appartiene al programma del preparatore
    (es. 'Lunedì - Seduta A (W1)', 'Seduta B', 'Venerdì - Seduta C (W3)')
    e restituisce (seduta_letter, current_week).
    """
    name_up = (workout_name or "").upper()
    seduta: Optional[str] = None
    if "SEDUTA A" in name_up or "PALESTRA A" in name_up:
        seduta = "A"
    elif "SEDUTA B" in name_up or "PALESTRA B" in name_up:
        seduta = "B"
    elif "SEDUTA C" in name_up or "PALESTRA C" in name_up:
        seduta = "C"

    if not seduta:
        return None

    m = re.search(r"\bW([1-8])\b", name_up)
    week = int(m.group(1)) if m else 1
    return seduta, week


def garmin_json_to_proposal(detail: dict[str, Any]) -> WorkoutProposal:
    """
    Converte il JSON dettagliato restituito da `client.get_workout_by_id(workout_id)`
    in un oggetto `WorkoutProposal` modificabile tramite bot o AI.
    """
    w_name = detail.get("workoutName") or "Allenamento Garmin"
    w_desc = detail.get("description") or ""
    sport_dto = detail.get("sportType") or {}
    sport_key = sport_dto.get("sportTypeKey") or "strength_training"
    if sport_key not in ("running", "strength_training", "cardio_training"):
        sport_key = "strength_training"

    segments = detail.get("workoutSegments") or []
    raw_steps: list[dict[str, Any]] = []
    if segments:
        raw_steps = segments[0].get("workoutSteps") or []

    items: list[WorkoutItem] = []
    for st in raw_steps:
        dto_type = st.get("type", "")
        st_type_key = ((st.get("stepType") or {}).get("stepTypeKey") or "").lower()

        if dto_type == "ExecutableStepDTO":
            end_key = ((st.get("endCondition") or {}).get("conditionTypeKey") or "").lower()
            end_val = float(st.get("endConditionValue") or 0)
            item_type: Literal["warmup", "cooldown", "interval", "recovery"] = "interval"
            if st_type_key in ("warmup", "cooldown", "interval", "recovery"):
                item_type = st_type_key  # type: ignore

            items.append(
                _make_empty_item(
                    item_type=item_type,
                    duration_seconds=int(end_val) if end_key == "time" else 0,
                    distance_meters=int(end_val) if end_key == "distance" else 0,
                    use_lap_button=(end_key == "lap.button"),
                    category=st.get("category") or "",
                    exercise_name=st.get("exerciseName") or "",
                    notes=st.get("description") or "",
                )
            )

        elif dto_type == "RepeatGroupDTO":
            iterations = int(st.get("numberOfIterations") or 1)
            sub_steps = st.get("workoutSteps") or []
            work_subs = [
                s for s in sub_steps
                if ((s.get("stepType") or {}).get("stepTypeKey") or "").lower() not in ("rest", "recovery")
            ]
            rest_subs = [
                s for s in sub_steps
                if ((s.get("stepType") or {}).get("stepTypeKey") or "").lower() in ("rest", "recovery")
            ]

            if len(work_subs) <= 1:
                ws = work_subs[0] if work_subs else {}
                rs = rest_subs[0] if rest_subs else {}
                end_key = ((ws.get("endCondition") or {}).get("conditionTypeKey") or "").lower()
                end_val = float(ws.get("endConditionValue") or 0)
                r_end_key = ((rs.get("endCondition") or {}).get("conditionTypeKey") or "").lower()
                r_end_val = float(rs.get("endConditionValue") or 0)
                w_val = float(ws.get("weightValue") or 0.0)

                if sport_key in ("running", "cardio_training") and not ws.get("category"):
                    items.append(
                        _make_empty_item(
                            item_type="repeat_intervals",
                            sets=iterations,
                            duration_seconds=int(end_val) if end_key == "time" else 0,
                            distance_meters=int(end_val) if end_key == "distance" else 0,
                            rest_seconds=int(r_end_val) if r_end_key == "time" else 60,
                            rest_use_lap_button=(r_end_key == "lap.button"),
                            rest_description=rs.get("description") or "",
                            notes=ws.get("description") or st.get("description") or "",
                        )
                    )
                else:
                    items.append(
                        _make_empty_item(
                            item_type="exercise_sets",
                            sets=iterations,
                            reps=int(end_val) if end_key == "reps" else 0,
                            duration_seconds=int(end_val) if end_key == "time" else 0,
                            use_lap_button=(end_key == "lap.button"),
                            rest_seconds=int(r_end_val) if r_end_key == "time" else 60,
                            rest_use_lap_button=(r_end_key == "lap.button"),
                            rest_description=rs.get("description") or "",
                            category=ws.get("category") or "CORE",
                            exercise_name=ws.get("exerciseName") or "",
                            weight_kg=w_val,
                            notes=ws.get("description") or st.get("description") or "",
                        )
                    )
            else:
                stations: list[CircuitStation] = []
                idx = 0
                while idx < len(sub_steps):
                    curr = sub_steps[idx]
                    c_type = ((curr.get("stepType") or {}).get("stepTypeKey") or "").lower()
                    if c_type not in ("rest", "recovery"):
                        end_key = ((curr.get("endCondition") or {}).get("conditionTypeKey") or "").lower()
                        end_val = float(curr.get("endConditionValue") or 0)
                        st_rest = 0
                        if idx + 1 < len(sub_steps) - 1:
                            nxt = sub_steps[idx + 1]
                            nxt_type = ((nxt.get("stepType") or {}).get("stepTypeKey") or "").lower()
                            if nxt_type in ("rest", "recovery"):
                                st_rest = int(float(nxt.get("endConditionValue") or 0))
                                idx += 1
                        stations.append(
                            CircuitStation(
                                category=curr.get("category") or "CORE",
                                exercise_name=curr.get("exerciseName") or "",
                                reps=int(end_val) if end_key == "reps" else 0,
                                duration_seconds=int(end_val) if end_key == "time" else 0,
                                use_lap_button=(end_key == "lap.button"),
                                weight_kg=float(curr.get("weightValue") or 0.0),
                                rest_seconds=st_rest,
                                notes=curr.get("description") or "",
                            )
                        )
                    idx += 1

                last_rest = 60
                if rest_subs:
                    last_rest = int(float(rest_subs[-1].get("endConditionValue") or 60))

                items.append(
                    _make_empty_item(
                        item_type="circuit",
                        circuit_rounds=iterations,
                        circuit_rest_between_rounds=last_rest,
                        circuit_stations=stations,
                        notes=st.get("description") or f"Circuito {iterations} giri",
                    )
                )

    return WorkoutProposal(
        workout_name=w_name,
        sport_type=sport_key,  # type: ignore
        description=w_desc,
        items=items,
    )
