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


def build_coach_workout(
    seduta: str,
    week: int = 1,
    weights_map: Optional[dict[str, float]] = None,
) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal completo per la Seduta A (Lunedì), B (Mercoledì) o C (Venerdì)
    nella settimana specificata (W1..W8), includendo:
    1. Riscaldamento Generale (dal foglio Mobilita e Core)
    2. Mobilità Generale (dal foglio Mobilita e Core)
    3. Mobilità Specifica caviglia, anca, colonna (dal foglio Mobilita e Core)
    4. Esercizi di Forza (con Nome + Scopo + Dose della settimana + Esecuzione nelle note e Recupero)
       con applicazione dei carichi (weight_kg) salvati dagli allenamenti svolti.
    5. Core / Defaticamento finale (Brace supino + Heel Slide dal foglio Mobilita e Core)
    """
    s_key = seduta.strip().upper()
    if s_key not in SEDUTA_META:
        s_key = "A"
    w_num = max(1, min(8, int(week)))

    s_info = SEDUTA_META[s_key]
    w_info = WEEK_CONFIG[w_num]
    is_deload = bool(w_info["is_deload"])

    # Se non viene fornito weights_map, caricalo dal database locale dei pesi salvati
    if weights_map is None:
        try:
            from garmin_core.weight_tracker import load_saved_weights
            saved_db = load_saved_weights()
            weights_map = dict(saved_db.get("by_exercise", {}))
            seduta_weights = saved_db.get("by_seduta", {}).get(s_key, {}).get("weights", {})
            if seduta_weights:
                weights_map.update(seduta_weights)
        except Exception:
            weights_map = {}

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
        # 2. Mobilità Generale (avanzamento con tasto LAP)
        _make_empty_item(
            item_type="warmup",
            use_lap_button=True,
            duration_seconds=0,
            category="SHRUG",
            exercise_name="SCAPULAR_RETRACTION",
            notes=(
                f"MOBILITÀ GENERALE (~{mob_gen_sec // 60} min){deload_banner} | "
                "Avanzamento: premi il tasto LAP quando hai finito | "
                "1) Respirazione diaframmatica supina: 4–5 respiri lenti (rilassamento e consapevolezza tronco, nessun trattenimento) | "
                "2) Mobilità controllata di anche da seduto o in appoggio: 1×6–8 per lato (movimento d'anca a range medio senza compensi lombari) | "
                "3) Scapole e spalle: retrazione/protrazione leggera 1×8–10 (preparare cintura scapolare; no overhead forzato o circonduzioni ampie dolorose)."
            ),
        ),
        # 3. Mobilità Specifica (avanzamento con tasto LAP)
        _make_empty_item(
            item_type="warmup",
            use_lap_button=True,
            duration_seconds=0,
            category="WARM_UP",
            exercise_name="STRETCH_LUNGING_HIP_FLEXOR",
            notes=(
                f"MOBILITÀ SPECIFICA (~{mob_spec_sec // 60} min - Caviglia, Anca, Colonna) | "
                "Avanzamento: premi il tasto LAP quando hai finito | "
                "1) Caviglia: Pompaggi in flesso-estensione da seduto (2×10–15, mobilità sagittale protetta, no inversione/eversione forzata) "
                "+ Dorsiflessione al muro knee-to-wall (2×6–8 escursione breve, tallone a terra solo se indolore) | "
                "2) Anca: Allungamento flessori anca in appoggio stabile (2×15–20s per lato, bacino neutro senza inarcare la schiena) | "
                "3) Colonna: Respirazione e set neutro del bacino supino (2×5 respiri, controllo lombopelvico senza fine corsa)."
            ),
        ),
    ]

    # 4. Esercizi principali del blocco Forza
    for ex in s_info["exercises"]:
        ex_key = f"{ex['category']}:{ex['exercise_name']}"
        w_val = float(weights_map.get(ex_key, 0.0)) if weights_map else 0.0
        w_note = f" | Carico: {w_val:g} kg" if w_val > 0 else ""
        note_str = (
            f"{ex['num']}. {ex['name']} ({w_info['dose_str']}){w_note} | "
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
                weight_kg=w_val,
                notes=note_str,
            )
        )

    # 5. Blocco Core / Defaticamento (6-8 min)
    core_ex = s_info["core"]
    core_key = f"{core_ex['category']}:{core_ex['exercise_name']}"
    core_w = float(weights_map.get(core_key, 0.0)) if weights_map else 0.0
    core_w_note = f" | Carico: {core_w:g} kg" if core_w > 0 else ""
    core_note = (
        f"6. CORE / DEFATICAMENTO: {core_ex['name']} ({w_info['core_dose_str']}){core_w_note} | "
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
            weight_kg=core_w,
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


# Configurazione del Piano 9 Settimane: TEAM VOLPE | CORSA AEROBICA E TRAINO (Novembre-Dicembre 2026)
# Peso corporeo di riferimento dell'atleta: 75.5 kg -> 30% PC = 22.5 kg (22.65 kg), 35% PC = 26.5 kg (26.42 kg)
VOLPE_WEEK_CONFIG: dict[int, dict[str, Any]] = {
    1: {
        "label": "W1 - Scarico (4×400m Aerobico)",
        "short": "W1 Scarico (4×400m)",
        "dose_str": "4×400m rec 90s",
        "phase": "SCARICO",
        "kind": "aerobic",
        "obiettivo": "Base aerobica facile e ripresa del ciclo",
        "reps": 4,
        "distance_m": 400,
        "total_vol": "1.600 m",
        "rest_sec": 90,
        "rest_label": "90'' cammino/jog",
        "intensity": "RPE 3–4; ritmo conversazionale e uniforme (Zona 2 Garmin)",
        "hr_zone": 2,
        "pace_fast": "3:50",
        "pace_slow": "4:00",
        "criteri": "Nessuna progressione finale; mantenere respirazione e tecnica rilassate. Non aggiungere volume anche se sembra facile.",
        "duration_est": "30–40 min",
    },
    2: {
        "label": "W2 - Carico (3×600m Progressione)",
        "short": "W2 Carico (3×600m)",
        "dose_str": "3×600m rec 2m",
        "phase": "CARICO",
        "kind": "aerobic",
        "obiettivo": "Prima progressione aerobica",
        "reps": 3,
        "distance_m": 600,
        "total_vol": "1.800 m",
        "rest_sec": 120,
        "rest_label": "2' cammino/jog",
        "intensity": "RPE 4 → 5 → 5–6; progressione controllata tra le serie, non massimale",
        "hr_zone": 2,
        "pace_fast": "3:35",
        "pace_slow": "3:45",
        "criteri": "Ultimo tratto più brillante ma senza arrivare a soglia o trasformare la seduta in un test. Ritmo sostenibile e ripetibile.",
        "duration_est": "35–45 min",
    },
    3: {
        "label": "W3 - Scarico (4×400m Recupero)",
        "short": "W3 Scarico (4×400m)",
        "dose_str": "4×400m rec 90s",
        "phase": "SCARICO",
        "kind": "aerobic",
        "obiettivo": "Recupero attivo e consolidamento",
        "reps": 4,
        "distance_m": 400,
        "total_vol": "1.600 m",
        "rest_sec": 90,
        "rest_label": "90'' cammino/jog",
        "intensity": "RPE 3–4; ritmo conversazionale (Zona 2 Garmin)",
        "hr_zone": 2,
        "pace_fast": "3:50",
        "pace_slow": "4:00",
        "criteri": "Ritmo uniforme, nessuna chiusura veloce. Mantenere la routine e ridurre la fatica.",
        "duration_est": "30–40 min",
    },
    4: {
        "label": "W4 - Carico (5×400m Volume Aerobico)",
        "short": "W4 Carico (5×400m)",
        "dose_str": "5×400m rec 1m45s",
        "phase": "CARICO",
        "kind": "aerobic",
        "obiettivo": "Progressione del volume aerobico",
        "reps": 5,
        "distance_m": 400,
        "total_vol": "2.000 m",
        "rest_sec": 105,
        "rest_label": "90''–2' cammino/jog (1m 45s)",
        "intensity": "RPE 4–6 in progressione tra le ripetizioni",
        "hr_zone": 2,
        "pace_fast": "3:35",
        "pace_slow": "3:45",
        "criteri": "Le ultime ripetizioni possono essere leggermente più rapide mantenendo tecnica invariata; niente sprint finale o lavoro alla soglia.",
        "duration_est": "35–45 min",
    },
    5: {
        "label": "W5 - Scarico/Ponte (4×400m)",
        "short": "W5 Scarico (4×400m)",
        "dose_str": "4×400m rec 90s",
        "phase": "SCARICO",
        "kind": "aerobic",
        "obiettivo": "Mantenimento della base aerobica (settimana ponte)",
        "reps": 4,
        "distance_m": 400,
        "total_vol": "1.600 m",
        "rest_sec": 90,
        "rest_label": "90'' cammino/jog",
        "intensity": "RPE 3–4; facile e uniforme (Zona 2 Garmin)",
        "hr_zone": 2,
        "pace_fast": "3:50",
        "pace_slow": "4:00",
        "criteri": "Settimana di scarico/ponte prima del blocco traino: nessuna progressione finale.",
        "duration_est": "30–40 min",
    },
    6: {
        "label": "W6 - Carico Traino 30% PC (4×15m Slitta)",
        "short": "W6 Traino 30% (4×15m)",
        "dose_str": "4×15m Slitta 22.5 kg (30% PC)",
        "phase": "CARICO",
        "kind": "sled",
        "obiettivo": "Traino resistito: prima esposizione (spinta orizzontale e qualità tecnica)",
        "reps": 4,
        "distance_m": 15,
        "total_vol": "60 m resistiti (4 × 15 m)",
        "pct_bw": 30,
        "weight_kg": 22.5,
        "rest_sec": 210,
        "rest_label": "3'–4' completi (3m 30s)",
        "intensity": "30% del peso corporeo (~22,5 kg su 75,5 kg) come carico aggiunto (dischi), esclusa la massa della slitta vuota",
        "criteri": "Usare sempre stessa slitta, superficie, modalità di partenza e distanza (15 m). Interrompere se la tecnica o i tempi peggiorano.",
        "duration_est": "35–45 min",
    },
    7: {
        "label": "W7 - Scarico (4×400m Mantenimento)",
        "short": "W7 Scarico (4×400m)",
        "dose_str": "4×400m rec 90s",
        "phase": "SCARICO",
        "kind": "aerobic",
        "obiettivo": "Mantenimento della base aerobica tra le sedute di traino",
        "reps": 4,
        "distance_m": 400,
        "total_vol": "1.600 m",
        "rest_sec": 90,
        "rest_label": "90'' cammino/jog",
        "intensity": "RPE 3–4; facile e uniforme (Zona 2 Garmin)",
        "hr_zone": 2,
        "pace_fast": "3:50",
        "pace_slow": "4:00",
        "criteri": "Nessuna aggiunta di sprint o ripetute; priorità assoluta al recupero.",
        "duration_est": "30–40 min",
    },
    8: {
        "label": "W8 - Carico Traino 35% PC (4×15m Slitta)",
        "short": "W8 Traino 35% (4×15m)",
        "dose_str": "4×15m Slitta 26.5 kg (35% PC)",
        "phase": "CARICO",
        "kind": "sled",
        "obiettivo": "Traino resistito: progressione del carico",
        "reps": 4,
        "distance_m": 15,
        "total_vol": "60 m resistiti (4 × 15 m)",
        "pct_bw": 35,
        "weight_kg": 26.5,
        "rest_sec": 210,
        "rest_label": "3'–4' completi (3m 30s)",
        "intensity": "35% del peso corporeo (~26,5 kg su 75,5 kg) come carico aggiunto (dischi, esclusa slitta); SOLO se il 30% in W6 è stato ben tollerato",
        "criteri": "Volume invariato (4×15m): aumenta solo il carico. Se la qualità tecnica o i tempi calano, ripetere il carico precedente (30% PC = 22,5 kg).",
        "duration_est": "35–45 min",
    },
    9: {
        "label": "W9 - Scarico Finale (4×400m)",
        "short": "W9 Scarico (4×400m)",
        "dose_str": "4×400m rec 90s",
        "phase": "SCARICO",
        "kind": "aerobic",
        "obiettivo": "Mantenimento aerobico e recupero finale del blocco",
        "reps": 4,
        "distance_m": 400,
        "total_vol": "1.600 m",
        "rest_sec": 90,
        "rest_label": "90'' cammino/jog",
        "intensity": "RPE 3–4; ritmo facile e regolare (Zona 2 Garmin)",
        "hr_zone": 2,
        "pace_fast": "3:50",
        "pace_slow": "4:00",
        "criteri": "Non recuperare la seduta con doppie sedute ravvicinate; data spostabile nella stessa settimana.",
        "duration_est": "30–40 min",
    },
}


def build_volpe_running_workout(week: int = 1) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal per il piano di 9 settimane 'Corsa e traino Volpe (W1..W9)'
    (Team Volpe — Novembre/Dicembre 2026):
    - Nelle settimane aerobiche (W1, W2, W3, W4, W5, W7, W9): modalità `running` (Corsa GPS)
      con Riscaldamento aerobico (10 min) + Tecnica di corsa e attivazione (Tasto LAP) +
      Ripetute (4×400m, 3×600m o 5×400m) + Defaticamento (5 min).
    - Nelle settimane di Traino (W6 al 30% PC e W8 al 35% PC): modalità `strength_training` (Opzione 2)
      con Attivazione specifica (mobilità dinamica e skip con Tasto LAP + 3 accelerazioni progressive 10-15m) +
      4 serie di `SLED:FORWARD_DRAG` (Traino con slitta in avanti, 15m, carico 22.5 kg / 26.5 kg, rec 3m 30s) +
      Defaticamento (5 min).
    - In tutti i recuperi: dopo il countdown del recupero effettivo, è inserito uno step di attesa
      con pressione del tasto LAP (`rest_use_lap_button=True`) così la ripetuta/serie successiva
      parte solo quando sei pronto.
    """
    w_num = max(1, min(9, int(week)))
    w_info = VOLPE_WEEK_CONFIG[w_num]
    workout_name = f"Corsa e traino Volpe (W{w_num})"

    if w_info["kind"] == "aerobic":
        items: list[WorkoutItem] = [
            # 1. Riscaldamento aerobico (8-10 min) dal foglio PROTOCOLLI
            _make_empty_item(
                item_type="warmup",
                duration_seconds=600,
                notes=(
                    "RISCALDAMENTO AEROBICO (8–10 min) | "
                    "Contenuto: Corsa blanda continua a ritmo facile (RPE 2-3). "
                    "Indicazioni: Progressione graduale; arrivare caldi senza fiato corto prima della tecnica."
                ),
            ),
            # 2. Tecnica di corsa e attivazione (avanzamento con tasto LAP)
            _make_empty_item(
                item_type="warmup",
                use_lap_button=True,
                duration_seconds=0,
                notes=(
                    "TECNICA DI CORSA E ATTIVAZIONE | "
                    "Contenuto: Mobilità dinamica di anche e caviglie + skip, A-skip, calciata e andature di corsa. "
                    "Avanzamento: Posizionati sulla linea di partenza e premi il tasto LAP quando sei pronto per iniziare le ripetute!"
                ),
            ),
            # 3. Blocco principale di ripetute aerobiche (4x400m, 3x600m o 5x400m)
            # Recupero: countdown effettivo + attesa pressione tasto LAP
            _make_empty_item(
                item_type="repeat_intervals",
                sets=w_info["reps"],
                distance_meters=w_info["distance_m"],
                rest_seconds=w_info["rest_sec"],
                rest_use_lap_button=True,
                rest_description=(
                    f"Recupero attivo ({w_info['rest_label']}): cammino o jogging molto blando. "
                    "Al termine del timer, premi LAP quando sei pronto a partire."
                ),
                hr_zone=0,
                pace_min_per_km_fast=w_info.get("pace_fast", ""),
                pace_min_per_km_slow=w_info.get("pace_slow", ""),
                notes=(
                    f"LAVORO PRINCIPALE ({w_info['phase']}): {w_info['reps']} × {w_info['distance_m']} m (Totale: {w_info['total_vol']}) | "
                    f"Target passo: {w_info.get('pace_fast', '')}–{w_info.get('pace_slow', '')}/km | "
                    f"Obiettivo: {w_info['obiettivo']} | "
                    f"Intensità: {w_info['intensity']} | "
                    f"Criteri tecnici: {w_info['criteri']}"
                ),
            ),
            # 4. Defaticamento (5 min) dal foglio PROTOCOLLI
            _make_empty_item(
                item_type="cooldown",
                duration_seconds=300,
                notes=(
                    "DEFATICAMENTO (5 min) | "
                    "Contenuto: Cammino o corsa molto blanda; breve mobilità se utile. "
                    "Obiettivo: Rientro graduale. Non aggiungere condizionamento extra e non allungare la seduta oltre 60 min."
                ),
            ),
        ]
        description = (
            f"Team Volpe - Piano 9 Settimane | {w_info['label']} ({w_info['phase']}). "
            f"Obiettivo: {w_info['obiettivo']}. Riscaldamento + Tecnica (Tasto Lap) + Lavoro: {w_info['reps']}×{w_info['distance_m']}m ({w_info['total_vol']}), "
            f"Rec: {w_info['rest_label']} + Tasto Lap. Durata stimata: {w_info['duration_est']}."
        )
        return WorkoutProposal(
            workout_name=workout_name,
            sport_type="running",
            description=description,
            items=items,
        )

    # Settimane di Traino con Slitta (W6 = 30% PC -> 22.5 kg, W8 = 35% PC -> 26.5 kg) — Opzione 2 (strength_training con SLED:FORWARD_DRAG)
    items_sled: list[WorkoutItem] = [
        # 1. Attivazione prima del traino: Mobilità dinamica + Skip/A-skip (avanzamento con tasto LAP)
        _make_empty_item(
            item_type="warmup",
            use_lap_button=True,
            duration_seconds=0,
            category="WARM_UP",
            exercise_name="WALKING_HIGH_KNEES",
            notes=(
                "ATTIVAZIONE PRIMA DEL TRAINO - FASE 1 (Mobilità dinamica + Skip/A-skip) | "
                "Contenuto: Mobilità dinamica di anche e caviglie + skip / A-skip controllati (~8 min). "
                "Obiettivo: Postura stabile e preparazione alla spinta orizzontale. "
                "Avanzamento: premi il tasto LAP quando hai finito e sei pronto per le accelerazioni!"
            ),
        ),
        # 2. Attivazione prima del traino: 3 accelerazioni progressive di 10-15 m (libere senza slitta)
        _make_empty_item(
            item_type="exercise_sets",
            sets=3,
            use_lap_button=True,
            rest_seconds=60,
            rest_use_lap_button=True,
            rest_description="Recupero ampio tra gli allunghi di attivazione (60s). Al termine del timer, premi LAP quando sei pronto.",
            category="RUN",
            exercise_name="SPRINT",
            notes=(
                "ATTIVAZIONE PRIMA DEL TRAINO - FASE 2: 3 × 10–15 m Accelerazioni progressive libere (Premi LAP a fine dei 15 m) | "
                "Indicazioni: Progressione fluida, ultima accelerazione NON massimale; recupero completo prima della slitta."
            ),
        ),
        # 3. Lavoro principale: Traino pesante 4 × 15 m (SLED:FORWARD_DRAG) con peso target in kg
        _make_empty_item(
            item_type="exercise_sets",
            sets=w_info["reps"],
            reps=0,
            use_lap_button=True,
            rest_seconds=w_info["rest_sec"],
            rest_use_lap_button=True,
            rest_description=(
                f"Recupero completo {w_info['rest_label']} tra i traini. "
                "Al termine del timer, posizionati sulla slitta e premi LAP quando sei pronto a partire."
            ),
            category="SLED",
            exercise_name="FORWARD_DRAG",
            weight_kg=float(w_info["weight_kg"]),
            notes=(
                f"TRAINO PESANTE ({w_info['phase']}): {w_info['reps']} × 15 m Traino con slitta (Premi LAP a fine dei 15 m) | "
                f"Carico Target: {w_info['pct_bw']}% Peso Corporeo = +{w_info['weight_kg']} kg di dischi aggiunti (esclusa la massa della slitta vuota, calcolato su 75,5 kg) | "
                f"Obiettivo: {w_info['obiettivo']} | "
                f"Criteri tecnici: {w_info['criteri']} "
                "(Se necessario approccio conservativo: 20%→25% PC = 15→19 kg)."
            ),
        ),
        # 4. Defaticamento (5 min)
        _make_empty_item(
            item_type="cooldown",
            duration_seconds=300,
            category="RUN",
            exercise_name="WALK",
            notes=(
                "DEFATICAMENTO (5 min) | "
                "Contenuto: Cammino o corsa molto blanda; breve mobilità dolce se utile. "
                "Obiettivo: Rientro graduale senza aggiungere condizionamento extra."
            ),
        ),
    ]
    description_sled = (
        f"Team Volpe - Piano 9 Settimane | {w_info['label']} ({w_info['phase']}). "
        f"Attivazione 10-15m + 4×15m Traino Slitta al {w_info['pct_bw']}% PC (+{w_info['weight_kg']} kg dischi aggiunti), "
        f"Rec completo 3'30\" + Tasto Lap + Defat 5m. Durata: {w_info['duration_est']}."
    )
    return WorkoutProposal(
        workout_name=workout_name,
        sport_type="strength_training",
        description=description_sled,
        items=items_sled,
    )


# Configurazione del Piano 8 Settimane: TEAM VOLPE CICLO 2 (16 sedute: Mar Seduta A + Gio Seduta B)
# Alternanza CARICO (W1/3/5/7: salite <=50m + 200/150m) / SCARICO (W2/4/6/8: traino camminata pesante + sprint 30m + 200/150m)
VOLPE_2_WEEK_CONFIG: dict[int, dict[str, Any]] = {
    1: {
        "label": "W1 - CARICO (Salita 3×4×50m | 4×200+4×150m)",
        "short": "W1 Carico (A: 600m salita | B: 1400m)",
        "phase": "CARICO",
        "is_deload": False,
        "a": {
            "kind": "hills",
            "obiettivo": "Resistenza in salita",
            "hill_sets": 3,
            "hill_reps": 4,
            "hill_m": 50,
            "total_m": 600,
            "dose_str": "3 × 4 × 50 m (600 m totali)",
            "intensity": "RPE 6–7/10; ritmo sostenuto ma regolare",
            "rest_rep_sec": 35,
            "rest_set_sec": 180,
            "rest_label": "30–40\" tra ripetute; 3' tra serie",
            "tech_notes": "Pendenza costante; falcata efficace; busto stabile; non sprintare.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica",
            "reps_200": 4,
            "reps_150": 4,
            "total_m": 1400,
            "dose_str": "4 × 200 m + 4 × 150 m (1.400 m)",
            "intensity": "RPE 5–6/10; ritmo uniforme; tempi individuali",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:00",
            "pace_200_slow": "3:10",
            "pace_150_fast": "2:55",
            "pace_150_slow": "3:05",
            "tech_notes": "Prima i 200 m, poi i 150 m. Evitare cali marcati nelle ultime prove.",
        },
    },
    2: {
        "label": "W2 - SCARICO (Traino 3×15m + Sprint 3×30m | 2×200+4×150m)",
        "short": "W2 Scarico (A: traino+sprint | B: 1000m)",
        "phase": "SCARICO",
        "is_deload": True,
        "a": {
            "kind": "sled_sprint",
            "obiettivo": "Forza con traino + velocità",
            "sled_reps": 3,
            "sled_m": 15,
            "sled_total_m": 45,
            "sled_rpe": "RPE 7–8/10",
            "sled_extra_note": "Carico individualizzato (scegliere in base ad atleta, superficie e tenuta postura/spinta).",
            "sprint_reps": 3,
            "sprint_m": 30,
            "sprint_total_m": 90,
            "sprint_intensity": "95–100% solo se tecnicamente pulito",
            "dose_str": "3 × 15 m camminata pesante + 3 × 30 m sprint libero",
            "rest_sled_sec": 165,
            "transition_sec": 270,
            "rest_sprint_sec": 210,
            "rest_label": "2'30\"–3' tra traini; 4'–5' prima degli sprint; 3'–4' tra sprint",
            "tech_notes": "Traino in camminata, passi forti e continui. Sprint in blocco separato, non accoppiato rep per rep.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica – scarico",
            "reps_200": 2,
            "reps_150": 4,
            "total_m": 1000,
            "dose_str": "2 × 200 m + 4 × 150 m (1.000 m)",
            "intensity": "RPE 5/10; ritmo facile e omogeneo",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:15",
            "pace_200_slow": "3:25",
            "pace_150_fast": "3:10",
            "pace_150_slow": "3:20",
            "tech_notes": "Ridurre il volume, mantenere la fluidità e terminare con margine.",
        },
    },
    3: {
        "label": "W3 - CARICO (Salita 3×5×50m | 4×200+5×150m)",
        "short": "W3 Carico (A: 750m salita | B: 1550m)",
        "phase": "CARICO",
        "is_deload": False,
        "a": {
            "kind": "hills",
            "obiettivo": "Resistenza in salita",
            "hill_sets": 3,
            "hill_reps": 5,
            "hill_m": 50,
            "total_m": 750,
            "dose_str": "3 × 5 × 50 m (750 m totali)",
            "intensity": "RPE 6–7/10; ritmo sostenuto ma regolare",
            "rest_rep_sec": 35,
            "rest_set_sec": 180,
            "rest_label": "30–40\" tra ripetute; 3' tra serie",
            "tech_notes": "Conservare la meccanica fino all'ultima ripetuta.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica",
            "reps_200": 4,
            "reps_150": 5,
            "total_m": 1550,
            "dose_str": "4 × 200 m + 5 × 150 m (1.550 m)",
            "intensity": "RPE 5–6/10; ritmo uniforme",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:00",
            "pace_200_slow": "3:10",
            "pace_150_fast": "2:55",
            "pace_150_slow": "3:05",
            "tech_notes": "Controllare la differenza tra prima e ultima ripetuta.",
        },
    },
    4: {
        "label": "W4 - SCARICO (Traino 3×15m + Sprint 3×30m | 4×200+2×150m)",
        "short": "W4 Scarico (A: traino+sprint | B: 1100m)",
        "phase": "SCARICO",
        "is_deload": True,
        "a": {
            "kind": "sled_sprint",
            "obiettivo": "Forza con traino + velocità",
            "sled_reps": 3,
            "sled_m": 15,
            "sled_total_m": 45,
            "sled_rpe": "RPE 7–8/10",
            "sled_extra_note": "Carico individualizzato (stesso riferimento tecnico di W2).",
            "sprint_reps": 3,
            "sprint_m": 30,
            "sprint_total_m": 90,
            "sprint_intensity": "95–100% solo se tecnicamente pulito",
            "dose_str": "3 × 15 m camminata pesante + 3 × 30 m sprint libero",
            "rest_sled_sec": 165,
            "transition_sec": 270,
            "rest_sprint_sec": 210,
            "rest_label": "2'30\"–3' tra traini; 4'–5' prima degli sprint; 3'–4' tra sprint",
            "tech_notes": "Volume ridotto; mantenere qualità e recupero completo.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica – scarico",
            "reps_200": 4,
            "reps_150": 2,
            "total_m": 1100,
            "dose_str": "4 × 200 m + 2 × 150 m (1.100 m)",
            "intensity": "RPE 5/10; ritmo facile e omogeneo",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:15",
            "pace_200_slow": "3:25",
            "pace_150_fast": "3:10",
            "pace_150_slow": "3:20",
            "tech_notes": "Seduta controllata, senza cercare progressioni di ritmo.",
        },
    },
    5: {
        "label": "W5 - CARICO (Salita 4×4×50m | 6×200+3×150m)",
        "short": "W5 Carico (A: 800m salita | B: 1650m)",
        "phase": "CARICO",
        "is_deload": False,
        "a": {
            "kind": "hills",
            "obiettivo": "Resistenza in salita",
            "hill_sets": 4,
            "hill_reps": 4,
            "hill_m": 50,
            "total_m": 800,
            "dose_str": "4 × 4 × 50 m (800 m totali)",
            "intensity": "RPE 6–7/10; regolarità tra le serie",
            "rest_rep_sec": 35,
            "rest_set_sec": 180,
            "rest_label": "30–40\" tra ripetute; 3' tra serie",
            "tech_notes": "Aumenta una serie rispetto alla settimana 3, senza aumentare la distanza.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica",
            "reps_200": 6,
            "reps_150": 3,
            "total_m": 1650,
            "dose_str": "6 × 200 m + 3 × 150 m (1.650 m)",
            "intensity": "RPE 5–6/10; ritmo uniforme",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:00",
            "pace_200_slow": "3:10",
            "pace_150_fast": "2:55",
            "pace_150_slow": "3:05",
            "tech_notes": "Priorità alla ripetibilità dei 200 m.",
        },
    },
    6: {
        "label": "W6 - SCARICO (Traino 3×15m + Sprint 3×30m | 2×200+5×150m)",
        "short": "W6 Scarico (A: traino+sprint | B: 1150m)",
        "phase": "SCARICO",
        "is_deload": True,
        "a": {
            "kind": "sled_sprint",
            "obiettivo": "Forza con traino + velocità",
            "sled_reps": 3,
            "sled_m": 15,
            "sled_total_m": 45,
            "sled_rpe": "RPE 7–8/10",
            "sled_extra_note": "Possibile lieve aumento del carico rispetto a W2/W4 solo se postura e passo restano puliti; non aumentare il numero di ripetizioni.",
            "sprint_reps": 3,
            "sprint_m": 30,
            "sprint_total_m": 90,
            "sprint_intensity": "95–100% solo se tecnicamente pulito",
            "dose_str": "3 × 15 m camminata pesante + 3 × 30 m sprint libero",
            "rest_sled_sec": 165,
            "transition_sec": 270,
            "rest_sprint_sec": 210,
            "rest_label": "2'30\"–3' tra traini; 4'–5' prima degli sprint; 3'–4' tra sprint",
            "tech_notes": "Volume di scarico; se la tecnica è stabile si può aumentare lievemente il carico della slitta, non il numero di ripetizioni.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica – scarico",
            "reps_200": 2,
            "reps_150": 5,
            "total_m": 1150,
            "dose_str": "2 × 200 m + 5 × 150 m (1.150 m)",
            "intensity": "RPE 5/10; ritmo facile e omogeneo",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:15",
            "pace_200_slow": "3:25",
            "pace_150_fast": "3:10",
            "pace_150_slow": "3:20",
            "tech_notes": "Non compensare il volume ridotto aumentando l'intensità.",
        },
    },
    7: {
        "label": "W7 - CARICO (Salita 4×5×50m | 5×200+5×150m)",
        "short": "W7 Carico (A: 1000m salita | B: 1750m)",
        "phase": "CARICO",
        "is_deload": False,
        "a": {
            "kind": "hills",
            "obiettivo": "Resistenza in salita",
            "hill_sets": 4,
            "hill_reps": 5,
            "hill_m": 50,
            "total_m": 1000,
            "dose_str": "4 × 5 × 50 m (1.000 m totali)",
            "intensity": "RPE 6–7/10; regolarità tecnica",
            "rest_rep_sec": 35,
            "rest_set_sec": 180,
            "rest_label": "30–40\" tra ripetute; 3' tra serie",
            "tech_notes": "Massimo volume di salita del ciclo. Interrompere se la tecnica decade.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica",
            "reps_200": 5,
            "reps_150": 5,
            "total_m": 1750,
            "dose_str": "5 × 200 m + 5 × 150 m (1.750 m)",
            "intensity": "RPE 5–6/10; ritmo uniforme",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:00",
            "pace_200_slow": "3:10",
            "pace_150_fast": "2:55",
            "pace_150_slow": "3:05",
            "tech_notes": "Massimo volume aerobico del ciclo; evitare accelerazioni finali.",
        },
    },
    8: {
        "label": "W8 - SCARICO (Traino 2×15m + Sprint 2×30m | 3×200+4×150m)",
        "short": "W8 Scarico finale (A: traino+sprint | B: 1200m)",
        "phase": "SCARICO",
        "is_deload": True,
        "a": {
            "kind": "sled_sprint",
            "obiettivo": "Forza con traino + velocità",
            "sled_reps": 2,
            "sled_m": 15,
            "sled_total_m": 30,
            "sled_rpe": "RPE 7/10",
            "sled_extra_note": "Scarico finale: carico gestibile, massima pulizia tecnica.",
            "sprint_reps": 2,
            "sprint_m": 30,
            "sprint_total_m": 60,
            "sprint_intensity": "sprint veloce e rilassato (95–100% solo se pulito)",
            "dose_str": "2 × 15 m camminata pesante + 2 × 30 m sprint libero",
            "rest_sled_sec": 165,
            "transition_sec": 270,
            "rest_sprint_sec": 210,
            "rest_label": "2'30\"–3' tra traini; 4'–5' prima degli sprint; 3'–4' tra sprint",
            "tech_notes": "Scarico finale: poche prove, qualità alta, nessuna fatica residua.",
        },
        "b": {
            "obiettivo": "Resistenza aerobica – scarico",
            "reps_200": 3,
            "reps_150": 4,
            "total_m": 1200,
            "dose_str": "3 × 200 m + 4 × 150 m (1.200 m)",
            "intensity": "RPE 5/10; ritmo controllato",
            "rest_rep_sec": 50,
            "rest_block_sec": 150,
            "rest_label": "45–60\" tra ripetute; 2'–3' tra blocchi",
            "pace_200_fast": "3:15",
            "pace_200_slow": "3:25",
            "pace_150_fast": "3:10",
            "pace_150_slow": "3:20",
            "tech_notes": "Chiudere il ciclo con margine; registrare tempi e RPE.",
        },
    },
}

_VOLPE_2_WARMUP_DRILLS_NOTE = (
    "RISCALDAMENTO FASI 2–10 (Tasto LAP al termine) | "
    "2) Circonduzioni articolari: 1×10/distretto (3–4', caviglie, anche, spalle) | "
    "3) Leg swings antero-post: 2×10/gamba (mobilità anca) | "
    "4) Leg swings laterali: 2×10/gamba (controllo bacino) | "
    "5) Walking lunges: 2×12 tot (ritmo continuo) | "
    "6) Glute bridge bilaterale: 2×15 (attivazione) | "
    "7) High knees run: 2×20 m (frequenza e postura) | "
    "8) Skip basso continuo: 2×30 m (economia di corsa) | "
    "9) Progressioni corsa: 4×60 m (60–80%) | "
    "10) Strides controllate: 2×80 m (non massimali). "
    "Premi LAP quando sei pronto per il lavoro principale."
)


def build_volpe_2_workout(seduta: str = "A", week: int = 1) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal per il nuovo ciclo Team Volpe Ciclo 2 (W1..W8, 16 sedute):
    - Seduta A (Martedì):
      - Settimane CARICO (W1/3/5/7): `running` con serie in salita <=50 m (3×4, 3×5, 4×4, 4×5 × 50 m).
      - Settimane SCARICO (W2/4/6/8): `strength_training` con `SLED:FORWARD_DRAG` (camminata pesante 15 m,
        carico individualizzato) + transizione 4'–5' + `RUN:SPRINT` (30 m sprint libero 95–100%).
    - Seduta B (Giovedì, W1..W8): `running` con blocco 200 m + recupero 2'–3' + blocco 150 m (1.000–1.750 m).
    """
    s_key = (seduta or "A").strip().upper()
    if s_key not in ("A", "B"):
        s_key = "A"

    w_num = max(1, min(8, int(week)))
    w_info = VOLPE_2_WEEK_CONFIG[w_num]
    spec = w_info["a"] if s_key == "A" else w_info["b"]

    if s_key == "A" and spec["kind"] == "sled_sprint":
        # Seduta A - SCARICO (strength_training: traino camminata pesante + transizione + sprint libero)
        items: list[WorkoutItem] = [
            _make_empty_item(
                item_type="warmup",
                duration_seconds=540,
                category="RUN",
                exercise_name="JOG",
                notes=(
                    "RISCALDAMENTO FASE 1 — Jogging progressivo (8–10 min) | "
                    "Da molto facile a medio."
                ),
            ),
            _make_empty_item(
                item_type="warmup",
                use_lap_button=True,
                duration_seconds=0,
                category="WARM_UP",
                exercise_name="WALKING_HIGH_KNEES",
                notes=_VOLPE_2_WARMUP_DRILLS_NOTE,
            ),
            _make_empty_item(
                item_type="exercise_sets",
                sets=int(spec["sled_reps"]),
                reps=0,
                use_lap_button=True,
                weight_kg=0.0,
                rest_seconds=int(spec["rest_sled_sec"]),
                rest_use_lap_button=True,
                rest_description=(
                    "Recupero completo 2'30\"–3' tra camminate con traino (timer 2'45\" + LAP alla partenza)."
                ),
                category="SLED",
                exercise_name="FORWARD_DRAG",
                notes=(
                    f"BLOCCO 1 — TRAINO CAMMINATA PESANTE ({w_info['phase']}): "
                    f"{spec['sled_reps']} × {spec['sled_m']} m ({spec['sled_total_m']} m totali) | "
                    f"{spec['sled_rpe']} | {spec['sled_extra_note']} "
                    "Premi LAP a fine dei 15 m. "
                    "Camminata forte e controllata; bacino stabile; passi continui; evitare cedimento tecnico. "
                    "Annotare carico slitta, superficie e percezione sforzo. "
                    f"Indicazioni: {spec['tech_notes']}"
                ),
            ),
            _make_empty_item(
                item_type="recovery",
                duration_seconds=int(spec["transition_sec"]),
                notes=(
                    "TRANSIZIONE TRAINO → VELOCITÀ (4'–5') | "
                    "Recupero completo prima del blocco di sprint libero (non accoppiare rep per rep)."
                ),
            ),
            _make_empty_item(
                item_type="recovery",
                use_lap_button=True,
                duration_seconds=0,
                notes="Posizionati per lo sprint libero da 30 m e premi LAP quando sei pronto.",
            ),
            _make_empty_item(
                item_type="exercise_sets",
                sets=int(spec["sprint_reps"]),
                reps=0,
                duration_seconds=0,
                use_lap_button=True,
                rest_seconds=int(spec["rest_sprint_sec"]),
                rest_use_lap_button=True,
                rest_description=(
                    "Recupero completo 3'–4' tra sprint liberi (timer 3'30\" + LAP alla partenza)."
                ),
                category="RUN",
                exercise_name="SPRINT",
                notes=(
                    f"BLOCCO 2 — VELOCITÀ PURA ({w_info['phase']}): "
                    f"{spec['sprint_reps']} × {spec['sprint_m']} m ({spec['sprint_total_m']} m totali) | "
                    f"Intensità: {spec['sprint_intensity']} | "
                    "Premi LAP a fine dei 30 m. Tecnica pulita; interrompere se la qualità cala o compare dolore >2/10."
                ),
            ),
            _make_empty_item(
                item_type="cooldown",
                duration_seconds=540,
                category="RUN",
                exercise_name="WALK",
                notes=(
                    "DEFATICAMENTO (8–10 min) | "
                    "Corsa molto blanda o camminata + mobilità leggera. "
                    "Annotare RPE complessivo della seduta, carico slitta e superficie."
                ),
            ),
        ]
        workout_name = f"Martedì - Volpe 2 Seduta A (W{w_num})"
        description = (
            f"Team Volpe Ciclo 2 - Seduta A | {w_info['label']} ({w_info['phase']}). "
            f"Obiettivo: {spec['obiettivo']}. Lavoro: {spec['dose_str']}. "
            f"Recuperi: {spec['rest_label']}."
        )
        return WorkoutProposal(
            workout_name=workout_name,
            sport_type="strength_training",
            description=description,
            items=items,
        )

    # Modalità running: Seduta A CARICO (salite) oppure Seduta B (200 m + 150 m)
    items_run: list[WorkoutItem] = [
        _make_empty_item(
            item_type="warmup",
            duration_seconds=540,
            notes=(
                "RISCALDAMENTO FASE 1 — Jogging progressivo (8–10 min) | "
                "Da molto facile a medio."
            ),
        ),
        _make_empty_item(
            item_type="warmup",
            use_lap_button=True,
            duration_seconds=0,
            notes=_VOLPE_2_WARMUP_DRILLS_NOTE,
        ),
    ]

    if s_key == "A":
        hill_sets = int(spec["hill_sets"])
        hill_reps = int(spec["hill_reps"])
        hill_m = float(spec["hill_m"])
        for s_idx in range(1, hill_sets + 1):
            items_run.append(
                _make_empty_item(
                    item_type="repeat_intervals",
                    sets=hill_reps,
                    distance_meters=0.0,
                    use_lap_button=True,
                    rest_seconds=int(spec["rest_rep_sec"]),
                    rest_use_lap_button=True,
                    rest_description=(
                        "Recupero 30–40\" tra ripetute in salita (timer 35\" + LAP alla partenza)."
                    ),
                    hr_zone=0,
                    notes=(
                        f"SERIE {s_idx}/{hill_sets} — RESISTENZA IN SALITA ({w_info['phase']}): "
                        f"{hill_reps} × {int(hill_m)} m (Totale seduta: {spec['total_m']} m) | "
                        f"{spec['intensity']} | Premi LAP al cono dei 50 m (avanzamento manuale). "
                        f"Annota tempo e qualità tecnica (stessa pendenza). "
                        f"Indicazioni: {spec['tech_notes']} Stop se dolore >2/10."
                    ),
                )
            )
            if s_idx < hill_sets:
                items_run.append(
                    _make_empty_item(
                        item_type="recovery",
                        duration_seconds=int(spec["rest_set_sec"]),
                        notes=(
                            f"RECUPERO TRA SERIE {s_idx}/{hill_sets} (3') | "
                            "Recupero completo prima della serie successiva in salita."
                        ),
                    )
                )
                items_run.append(
                    _make_empty_item(
                        item_type="recovery",
                        use_lap_button=True,
                        duration_seconds=0,
                        notes=f"Premi LAP quando sei pronto per iniziare la serie {s_idx + 1}/{hill_sets}.",
                    )
                )

        workout_name = f"Martedì - Volpe 2 Seduta A (W{w_num})"
        description = (
            f"Team Volpe Ciclo 2 - Seduta A | {w_info['label']} ({w_info['phase']}). "
            f"Obiettivo: {spec['obiettivo']}. Lavoro: {spec['dose_str']}. "
            f"Recuperi: {spec['rest_label']}."
        )
    else:
        # Seduta B: blocco 200 m + recupero 2'30" + LAP + blocco 150 m
        reps_200 = int(spec["reps_200"])
        reps_150 = int(spec["reps_150"])
        items_run.append(
            _make_empty_item(
                item_type="repeat_intervals",
                sets=reps_200,
                distance_meters=200.0,
                rest_seconds=int(spec["rest_rep_sec"]),
                rest_use_lap_button=True,
                rest_description=(
                    "Recupero 45–60\" tra ripetute aerobiche (timer 50\" + LAP alla partenza)."
                ),
                hr_zone=0,
                pace_min_per_km_fast=spec["pace_200_fast"],
                pace_min_per_km_slow=spec["pace_200_slow"],
                notes=(
                    f"BLOCCO 1 — {reps_200} × 200 m (Totale aerobico seduta: {spec['total_m']} m) | "
                    f"Target passo: {spec['pace_200_fast']}–{spec['pace_200_slow']}/km | "
                    f"Ordine: prima 200 m, poi 150 m | {spec['intensity']} (~65–75% vel. rif., evitare prove massimali) | "
                    "Cronometraggio: confrontare prima e ultima ripetuta. "
                    f"Indicazioni: {spec['tech_notes']} Stop se dolore >2/10."
                ),
            )
        )
        items_run.append(
            _make_empty_item(
                item_type="recovery",
                duration_seconds=int(spec["rest_block_sec"]),
                notes=(
                    "RECUPERO TRA BLOCCHI 200 m → 150 m (2'–3') | "
                    "Recupero attivo leggero prima del blocco dei 150 m."
                ),
            )
        )
        items_run.append(
            _make_empty_item(
                item_type="recovery",
                use_lap_button=True,
                duration_seconds=0,
                notes="Posizionati per il blocco dei 150 m e premi LAP quando sei pronto.",
            )
        )
        items_run.append(
            _make_empty_item(
                item_type="repeat_intervals",
                sets=reps_150,
                distance_meters=150.0,
                rest_seconds=int(spec["rest_rep_sec"]),
                rest_use_lap_button=True,
                rest_description=(
                    "Recupero 45–60\" tra ripetute aerobiche (timer 50\" + LAP alla partenza)."
                ),
                hr_zone=0,
                pace_min_per_km_fast=spec["pace_150_fast"],
                pace_min_per_km_slow=spec["pace_150_slow"],
                notes=(
                    f"BLOCCO 2 — {reps_150} × 150 m (Totale aerobico seduta: {spec['total_m']} m) | "
                    f"Target passo: {spec['pace_150_fast']}–{spec['pace_150_slow']}/km | "
                    f"{spec['intensity']} (~65–75% vel. rif., evitare prove massimali) | "
                    "Cronometraggio: confrontare prima e ultima ripetuta. "
                    f"Indicazioni: {spec['tech_notes']} Stop se dolore >2/10."
                ),
            )
        )
        workout_name = f"Giovedì - Volpe 2 Seduta B (W{w_num})"
        description = (
            f"Team Volpe Ciclo 2 - Seduta B | {w_info['label']} ({w_info['phase']}). "
            f"Obiettivo: {spec['obiettivo']}. Lavoro: {spec['dose_str']}. "
            f"Recuperi: {spec['rest_label']}."
        )

    items_run.append(
        _make_empty_item(
            item_type="cooldown",
            duration_seconds=540,
            notes=(
                "DEFATICAMENTO (8–10 min) | "
                "Corsa molto blanda o camminata + mobilità leggera. "
                "Annotare RPE complessivo della seduta"
                + (" e tempi 200 m / 150 m (differenza prima vs ultima)." if s_key == "B" else " e tempi/qualità tecnica salite.")
            ),
        )
    )
    return WorkoutProposal(
        workout_name=workout_name,
        sport_type="cardio_training" if s_key == "A" else "running",
        description=description,
        items=items_run,
    )


# Configurazione del Piano 13 Settimane: CORSA 10K (28 Dicembre 2026 - 28 Marzo 2027)
# W1 (28 dic - 3 gen): unica settimana di transizione con Volpe 1 W9 (Scarico 4x400m) -> 2 corse solo (MAR + DOM)
# Da W2 (4 gen): Team Volpe 2 (W1-W8, 4 gen - 28 feb) occupa Mar (A) + Gio (B) in W2-W9 -> 1 sola corsa solo (DOM), mantenuta anche in W10-W12 post-Volpe 2
# Scarichi riallineati a W5 (CP1, Volpe 2 W4 SCARICO) e W9 (CP2, Volpe 2 W8 SCARICO FINALE)
# Target realistico fine marzo (W13): Checkpoint / Test 10 km ~6:15–6:25/km (tarabile al CP2 W9)
# verso Fase 2 aprile–maggio a 6:00/km.
CORSA_10K_WEEK_CONFIG: dict[int, dict[str, Any]] = {
    1: {
        "label": "W1 - Base Aerobica Introduttiva (Transizione Volpe 1 W9)",
        "short": "W1 Base (Mar 35'+4x60m | Dom 40' Z2)",
        "phase": "M1 BASE",
        "is_deload": False,
        "mar": {
            "warmup_sec": 300,
            "main_sec": 2100,
            "strides_reps": 4,
            "strides_m": 60,
            "cooldown_sec": 300,
            "summary": "35' Z2 + 4×60m allunghi fluidi",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2400,
            "cooldown_sec": 300,
            "summary": "40' Z2 rigorosa (run/walk se FC sale)",
        },
    },
    2: {
        "label": "W2 - Base Aerobica (1 corsa/sett | Volpe 2 W1 CARICO)",
        "short": "W2 Base (Dom 45' Z2 — Mar Volpe 2 W1)",
        "phase": "M1 BASE",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2700,
            "cooldown_sec": 300,
            "summary": "45' Z2 rigorosa",
        },
    },
    3: {
        "label": "W3 - Base Aerobica (Volpe 2 W2 SCARICO)",
        "short": "W3 Base (Dom 50' Z2 — Volpe 2 W2)",
        "phase": "M1 BASE",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3000,
            "cooldown_sec": 300,
            "summary": "50' Z2 continua rigorosa",
        },
    },
    4: {
        "label": "W4 - Base Aerobica (Volpe 2 W3 CARICO)",
        "short": "W4 Base (Dom 55' Z2 — Volpe 2 W3)",
        "phase": "M1 BASE",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3300,
            "cooldown_sec": 300,
            "summary": "55' Z2 continua",
        },
    },
    5: {
        "label": "W5 - Scarico 1 + Checkpoint 1 (Volpe 2 W4 SCARICO)",
        "short": "W5 Scarico + CP1 (Dom 40' Z2 — Volpe 2 W4)",
        "phase": "SCARICO 1",
        "is_deload": True,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2400,
            "cooldown_sec": 300,
            "summary": "40' Z2 facile (Checkpoint 1 passo/FC vs W1)",
        },
    },
    6: {
        "label": "W6 - Volume Aerobico (Volpe 2 W5 CARICO)",
        "short": "W6 Volume (Dom 60' Z2 — Volpe 2 W5)",
        "phase": "M2 VOLUME",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3600,
            "cooldown_sec": 300,
            "summary": "60' Z2 continua",
        },
    },
    7: {
        "label": "W7 - Volume & Economia (Volpe 2 W6 SCARICO)",
        "short": "W7 Vol/Econ (Dom 50' Z2 + 10' Z3 — Volpe 2 W6)",
        "phase": "M2 VOLUME",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3000,
            "finish_z3_sec": 600,
            "cooldown_sec": 300,
            "summary": "50' Z2 + 10' Z3 bassa (~6:30–6:40/km, solo se Verde; altrimenti 60' Z2)",
        },
    },
    8: {
        "label": "W8 - Volume Controllato (Volpe 2 W7 CARICO MAX)",
        "short": "W8 Volume (Dom 60' Z2 — Volpe 2 W7)",
        "phase": "M2 VOLUME",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3600,
            "cooldown_sec": 300,
            "summary": "60' Z2 continua controllata (nessuna qualità extra su Volpe 2 W7 carico max)",
        },
    },
    9: {
        "label": "W9 - Scarico 2 Sistemico + Checkpoint 2 (Volpe 2 W8 SCARICO FINALE)",
        "short": "W9 Scarico 2 + CP2 (Dom 45' Z2 — Volpe 2 W8)",
        "phase": "SCARICO 2",
        "is_deload": True,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2700,
            "cooldown_sec": 300,
            "summary": "45' Z2 facile (CP2: scarico sistemico doppio + taratura ritmo W10–W13)",
        },
    },
    10: {
        "label": "W10 - Specifico 10K (Post-Volpe 2)",
        "short": "W10 Spec (Dom 35' Z2 + 2x10' @6:15-6:25)",
        "phase": "M3 SPECIFICO",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2100,
            "interval_reps": 2,
            "interval_sec": 600,
            "interval_rest_sec": 180,
            "pace_fast": "6:15",
            "pace_slow": "6:25",
            "interval_pace_note": "6:15–6:25/km (ritmo checkpoint 10K)",
            "cooldown_sec": 300,
            "summary": "35' Z2 + 2×10' @6:15–6:25/km (rec 3' Z2) + 5' defat",
        },
    },
    11: {
        "label": "W11 - Picco Specifico 10K",
        "short": "W11 Picco (Dom 30' Z2 + 2x15' @6:10-6:20)",
        "phase": "M3 PICCO",
        "is_deload": False,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 1800,
            "interval_reps": 2,
            "interval_sec": 900,
            "interval_rest_sec": 180,
            "pace_fast": "6:10",
            "pace_slow": "6:20",
            "interval_pace_note": "6:10–6:20/km (picco specifico 10K)",
            "cooldown_sec": 300,
            "summary": "30' Z2 + 2×15' @6:10–6:20/km (rec 3' Z2) + 5' defat",
        },
    },
    12: {
        "label": "W12 - Tapering Pre-Test (-35%)",
        "short": "W12 Tapering (Dom 30' Z2 + 2x5' @6:10-6:20)",
        "phase": "TAPERING",
        "is_deload": True,
        "mar": None,
        "dom": {
            "warmup_sec": 300,
            "main_sec": 1800,
            "interval_reps": 2,
            "interval_sec": 300,
            "interval_rest_sec": 120,
            "pace_fast": "6:10",
            "pace_slow": "6:20",
            "interval_pace_note": "6:10–6:20/km (richiamo brillante senza fatica)",
            "cooldown_sec": 300,
            "summary": "30' Z2 facile + 2×5' @6:10–6:20/km (rec 2' Z2) + 5' defat",
        },
    },
    13: {
        "label": "W13 - Test / Checkpoint 10K (Fine Marzo)",
        "short": "W13 Test 10K (Dom 10 km @6:10-6:25/km)",
        "phase": "TEST 10K",
        "is_deload": True,
        "mar": None,
        "dom": {
            "warmup_sec": 600,
            "test_distance_m": 10000,
            "pace_fast": "6:10",
            "pace_slow": "6:25",
            "cooldown_sec": 300,
            "summary": "Test / Checkpoint 10 km (partenza 6:25/km → 6:15–6:20/km; progressione finale se FC/tecnica pulite)",
        },
    },
}


def build_corsa_10k_workout(seduta: str = "DOM", week: int = 1) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal di corsa (`sport_type="running"`) per il piano
    CORSA_10K (W1..W13, Dicembre 2026 - Marzo 2027):
    - W1 (transizione Volpe 1 W9): `MAR` + `DOM`.
    - Da W2 (4 gen, inizio Volpe 2): solo `DOM` (se richiesto `MAR`, coerce a `DOM`).
    """
    s_key = (seduta or "DOM").strip().upper()
    if s_key not in ("MAR", "DOM"):
        s_key = "DOM"

    w_num = max(1, min(13, int(week)))
    w_info = CORSA_10K_WEEK_CONFIG[w_num]
    if s_key == "MAR" and not w_info.get("mar"):
        s_key = "DOM"
    spec = w_info["mar"] if s_key == "MAR" else w_info["dom"]

    items: list[WorkoutItem] = [
        _make_empty_item(
            item_type="warmup",
            duration_seconds=int(spec["warmup_sec"]),
            hr_zone=2,
            notes=(
                f"RISCALDAMENTO Z1/Z2 ({spec['warmup_sec'] // 60} min) | "
                "Partenza molto facile, respirazione nasale/conversazionale (Talk Test OK). "
                "Interrompi se dolore caviglia o ischiocrurali >2/10."
            ),
        )
    ]

    if "test_distance_m" in spec:
        items.append(
            _make_empty_item(
                item_type="interval",
                distance_meters=float(spec["test_distance_m"]),
                pace_min_per_km_fast=spec.get("pace_fast", ""),
                pace_min_per_km_slow=spec.get("pace_slow", ""),
                notes=(
                    "TEST / CHECKPOINT 10 KM (FINE MARZO): Parti controllato (~6:25/km primi 3 km), "
                    "stabilizza a 6:15–6:20/km dal 4° al 7° km, chiudi in progressione solo se FC e tecnica restano pulite. "
                    "Ritmo definitivo tarato al CP2 W9 (base per Fase 2 aprile–maggio verso 6:00/km)."
                ),
            )
        )
    else:
        if spec.get("main_sec"):
            items.append(
                _make_empty_item(
                    item_type="interval",
                    duration_seconds=int(spec["main_sec"]),
                    hr_zone=2,
                    notes=(
                        f"CORSA AEROBICA Z2 ({spec['main_sec'] // 60} min) | "
                        "Ritmo conversazionale (Talk Test: devi poter dire frasi intere). "
                        "Se la FC supera la Z2, inserisci 30-60s di cammino per riportarla giù."
                    ),
                )
            )
        if spec.get("finish_z3_sec"):
            items.append(
                _make_empty_item(
                    item_type="interval",
                    duration_seconds=int(spec["finish_z3_sec"]),
                    hr_zone=3,
                    notes=(
                        f"PROGRESSIONE FINALE Z3 BASSA ({spec['finish_z3_sec'] // 60} min, ~6:30–6:40/km) | "
                        "SOLO con semaforo HRV Verde e tecnica pulita; altrimenti resta in Z2."
                    ),
                )
            )
        if "interval_reps" in spec:
            pace_fast = spec.get("pace_fast", "")
            pace_slow = spec.get("pace_slow", "")
            hr_z = 0 if (pace_fast and pace_slow) else int(spec.get("interval_hr_zone", 3))
            items.append(
                _make_empty_item(
                    item_type="repeat_intervals",
                    sets=int(spec["interval_reps"]),
                    duration_seconds=int(spec["interval_sec"]),
                    rest_seconds=int(spec["interval_rest_sec"]),
                    rest_use_lap_button=False,
                    rest_description="Recupero attivo in Z2 facile o cammino veloce per abbassare la FC.",
                    hr_zone=hr_z,
                    pace_min_per_km_fast=pace_fast,
                    pace_min_per_km_slow=pace_slow,
                    notes=(
                        f"BLOCCO QUALITÀ ({w_info['phase']}): {spec['interval_reps']}×{spec['interval_sec'] // 60}' "
                        f"@ {spec['interval_pace_note']} | "
                        "Regola semaforo: con HRV Giallo converti in corsa facile Z2."
                    ),
                )
            )
        if spec.get("strides_reps"):
            items.append(
                _make_empty_item(
                    item_type="repeat_intervals",
                    sets=int(spec["strides_reps"]),
                    distance_meters=float(spec["strides_m"]),
                    rest_seconds=60,
                    rest_use_lap_button=False,
                    rest_description="Recupero 60s al passo per ripartire completamente fresco.",
                    notes=(
                        f"ALLUNGHI TECNICI ({spec['strides_reps']}×{spec['strides_m']} m) | "
                        "Corsa fluida e reattiva sulla cadenza (MAI sprint massimali: tutela ischiocrurali/caviglia)."
                    ),
                )
            )

    items.append(
        _make_empty_item(
            item_type="cooldown",
            duration_seconds=int(spec["cooldown_sec"]),
            notes=(
                f"DEFATICAMENTO ({spec['cooldown_sec'] // 60} min) | "
                "Cammino o jogging molto blando + breve mobilità dolce caviglia/anca."
            ),
        )
    )

    if s_key == "MAR":
        workout_name = f"Martedì - Corsa 10K (W{w_num})"
        day_label = "Martedì"
    else:
        workout_name = f"Domenica - Lungo 10K (W{w_num})"
        day_label = "Domenica"

    description = (
        f"Piano Corsa 10K - {day_label} | {w_info['label']} ({w_info['phase']}). "
        f"{spec['summary']}."
    )

    return WorkoutProposal(
        workout_name=workout_name,
        sport_type="running",
        description=description,
        items=items,
    )


CYCLETTE_Z2_WEEK_CONFIG: dict[int, dict[str, Any]] = {
    1: {
        "label": "W1 - Adattamento (20' totali)",
        "phase": "ADATTAMENTO",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 900,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 15' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    2: {
        "label": "W2 - Adattamento (20' totali)",
        "phase": "ADATTAMENTO",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 900,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 15' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    3: {
        "label": "W3 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    4: {
        "label": "W4 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    5: {
        "label": "W5 - Scarico 1 (15' opzionale)",
        "phase": "SCARICO 1",
        "is_deload": True,
        "warmup_sec": 120,
        "main_sec": 600,
        "cooldown_sec": 180,
        "hr_zone": 1,
        "summary": "Opzionale in scarico (preferibilmente saltare): 2' risc + 10' Z1 blanda + 3' defat",
    },
    6: {
        "label": "W6 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    7: {
        "label": "W7 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    8: {
        "label": "W8 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    9: {
        "label": "W9 - Scarico 2 (15' opzionale)",
        "phase": "SCARICO 2",
        "is_deload": True,
        "warmup_sec": 120,
        "main_sec": 600,
        "cooldown_sec": 180,
        "hr_zone": 1,
        "summary": "Opzionale in scarico (preferibilmente saltare): 2' risc + 10' Z1 blanda + 3' defat",
    },
    10: {
        "label": "W10 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    11: {
        "label": "W11 - Regime (25' totali)",
        "phase": "REGIME",
        "is_deload": False,
        "warmup_sec": 120,
        "main_sec": 1200,
        "cooldown_sec": 180,
        "hr_zone": 2,
        "summary": "2' risc + 20' Z2 bassa agile (85–95 rpm) + 3' defat",
    },
    12: {
        "label": "W12 - Tapering (15' opzionale)",
        "phase": "TAPERING",
        "is_deload": True,
        "warmup_sec": 120,
        "main_sec": 600,
        "cooldown_sec": 180,
        "hr_zone": 1,
        "summary": "Opzionale in tapering (preferibilmente saltare): 2' risc + 10' Z1 blanda + 3' defat",
    },
    13: {
        "label": "W13 - Test 10K (15' opzionale)",
        "phase": "TEST 10K",
        "is_deload": True,
        "warmup_sec": 120,
        "main_sec": 600,
        "cooldown_sec": 180,
        "hr_zone": 1,
        "summary": "Opzionale in settimana test (preferibilmente saltare): 2' risc + 10' Z1 blanda + 3' defat",
    },
}


def build_cyclette_z2_workout(week: int = 1) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal dedicato di Cyclette Z2 post-palestra (sport_type='cycling')
    per le settimane W1..W13 allineate a CORSA_10K.
    """
    w_num = max(1, min(13, int(week)))
    cfg = CYCLETTE_Z2_WEEK_CONFIG[w_num]
    is_deload = bool(cfg["is_deload"])

    if is_deload:
        main_notes = (
            f"SCARICO/TEST ({cfg['main_sec'] // 60} min Z1 blanda - OPZIONALE, preferibilmente saltare) | "
            "Solo con semaforo Verde e caviglia 0/10. Cadenza agile 85–95 rpm, resistenza leggera. "
            "Tetto Palestra + Cyclette <= 90 min."
        )
    else:
        main_notes = (
            f"CYCLETTE Z2 BASSA ({cfg['main_sec'] // 60} min, RPE 4 / Talk Test facile) | "
            "Cadenza agile 85–95 rpm, resistenza leggera: MAI spingere di quadricipite (specie Lunedì pre-Volpe 2 A). "
            "Solo con semaforo Verde e caviglia 0/10. Tetto Palestra + Cyclette <= 90 min."
        )

    items: list[WorkoutItem] = [
        _make_empty_item(
            item_type="warmup",
            duration_seconds=int(cfg["warmup_sec"]),
            hr_zone=1,
            notes=(
                f"RISCALDAMENTO CYCLETTE ({cfg['warmup_sec'] // 60} min) | "
                "Cadenza agile 85–95 rpm, resistenza molto leggera. Stop immediato se fastidio caviglia > 0/10."
            ),
        ),
        _make_empty_item(
            item_type="interval",
            duration_seconds=int(cfg["main_sec"]),
            hr_zone=int(cfg["hr_zone"]),
            notes=main_notes,
        ),
        _make_empty_item(
            item_type="cooldown",
            duration_seconds=int(cfg["cooldown_sec"]),
            hr_zone=1,
            notes=(
                f"DEFATICAMENTO ({cfg['cooldown_sec'] // 60} min) | "
                "Pedalata molto blanda a resistenza minima per favorire il recupero."
            ),
        ),
    ]

    return WorkoutProposal(
        workout_name=f"Cyclette Z2 Post-Palestra (W{w_num})",
        sport_type="cycling",
        description=f"Cyclette Z2 Post-Palestra | {cfg['label']} ({cfg['phase']}). {cfg['summary']}.",
        items=items,
    )


def detect_coach_seduta_from_name(workout_name: str) -> Optional[tuple[str, int]]:
    """
    Rileva se il nome di un allenamento appartiene al programma del preparatore:
    - 'VOLPE_2_A' / 'VOLPE_2_B' per Team Volpe Ciclo 2 (W1..W8) — controllato PRIMA di VOLPE e Seduta A/B!
    - 'CORSA_10K_MAR' / 'CORSA_10K_DOM' per il piano Corsa 10K (W1..W13)
    - 'CYCLETTE_Z2' per la cyclette aerobica post-palestra (W1..W13)
    - 'VOLPE' per il piano storico di 9 settimane Corsa e traino Volpe (W1..W9)
    - 'A', 'B', 'C' per le sedute di palestra (W1..W8)
    Restituisce (seduta_code, current_week).
    """
    name_up = (workout_name or "").upper()
    if "VOLPE 2" in name_up or "VOLPE_2" in name_up:
        m_v2 = re.search(r"\bW([1-8])\b", name_up)
        week_v2 = int(m_v2.group(1)) if m_v2 else 1
        sed_v2 = "VOLPE_2_B" if ("SEDUTA B" in name_up or "GIOVED" in name_up) else "VOLPE_2_A"
        return sed_v2, week_v2

    if "CORSA 10K" in name_up or "LUNGO 10K" in name_up:
        m_c = re.search(r"\bW(1[0-3]|[1-9])\b", name_up)
        week_c = int(m_c.group(1)) if m_c else 1
        sed_c = "CORSA_10K_DOM" if ("LUNGO" in name_up or "DOMENICA" in name_up) else "CORSA_10K_MAR"
        return sed_c, week_c

    if "CYCLETTE Z2" in name_up or "CYCLETTE POST-PALESTRA" in name_up:
        m_cy = re.search(r"\bW(1[0-3]|[1-9])\b", name_up)
        return "CYCLETTE_Z2", (int(m_cy.group(1)) if m_cy else 1)

    if any(k in name_up for k in ("CORSA & TRAINO", "CORSA E TRAINO", "TRAINO VOLPE", "TEAM VOLPE", "PIANO 9 SETTIMANE")):
        m_v = re.search(r"\bW([1-9])\b", name_up)
        return "VOLPE", (int(m_v.group(1)) if m_v else 1)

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
    if sport_key not in ("running", "strength_training", "cardio_training", "cycling"):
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
                has_lap_rest = any(
                    ((r_sub.get("endCondition") or {}).get("conditionTypeKey") or "").lower() == "lap.button"
                    for r_sub in rest_subs
                )
                w_val = float(ws.get("weightValue") or 0.0)

                if sport_key in ("running", "cardio_training", "cycling") and not ws.get("category"):
                    items.append(
                        _make_empty_item(
                            item_type="repeat_intervals",
                            sets=iterations,
                            duration_seconds=int(end_val) if end_key == "time" else 0,
                            distance_meters=int(end_val) if end_key == "distance" else 0,
                            rest_seconds=int(r_end_val) if r_end_key == "time" else (0 if has_lap_rest else 60),
                            rest_use_lap_button=has_lap_rest,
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
                            rest_seconds=int(r_end_val) if r_end_key == "time" else (0 if has_lap_rest else 60),
                            rest_use_lap_button=has_lap_rest,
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


_DAY_SHORT_IT = ("Lun", "Mar", "Mer", "Gio", "Ven", "Sab", "Dom")


def resolve_plan_schedule_dates(
    plan: str,
    seduta: str,
    week: int,
    reference_date: Optional[Any] = None,
    week_start_date: Optional[str] = None,
) -> list[tuple[str, str]]:
    """
    Calcola le date (YYYY-MM-DD, etichetta breve es. 'Lun 28/12') su cui pianificare
    una seduta nel calendario Garmin Connect in base al piano strutturato.
    """
    import datetime
    from zoneinfo import ZoneInfo

    plan_up = (plan or "PALESTRA").strip().upper()
    sed_up = (seduta or "ALL").strip().upper()

    if reference_date is None:
        today = datetime.datetime.now(ZoneInfo("Europe/Rome")).date()
    elif isinstance(reference_date, datetime.datetime):
        today = reference_date.date()
    elif isinstance(reference_date, str):
        today = datetime.date.fromisoformat(reference_date.strip()[:10])
    else:
        today = reference_date

    if week_start_date and str(week_start_date).strip():
        base_d = datetime.date.fromisoformat(str(week_start_date).strip()[:10])
        week_monday = base_d - datetime.timedelta(days=base_d.weekday())
    elif today.weekday() == 6 and not (plan_up == "CORSA_10K" and sed_up == "DOM"):
        # Domenica: pianifica per la settimana che inizia domani (lunedì)
        week_monday = today + datetime.timedelta(days=1)
    else:
        week_monday = today - datetime.timedelta(days=today.weekday())

    if plan_up in ("CYCLETTE", "CYCLETTE_Z2") or sed_up in ("CYCLETTE", "CYCLETTE_Z2"):
        offsets = [0, 2, 4]  # Lun, Mer, Ven
    elif plan_up == "PALESTRA":
        offsets = {"A": [0], "B": [2], "C": [4]}.get(sed_up, [0, 2, 4])
    elif plan_up == "VOLPE_2":
        offsets = {"A": [1], "B": [3]}.get(sed_up, [1, 3])
    elif plan_up == "VOLPE":
        offsets = [1]  # Mar
    elif plan_up == "CORSA_10K":
        if sed_up == "MAR":
            offsets = [1]
        elif sed_up == "DOM":
            offsets = [6]
        else:
            offsets = [1, 6] if int(week) == 1 else [6]
    else:
        offsets = []

    result: list[tuple[str, str]] = []
    for off in offsets:
        target = week_monday + datetime.timedelta(days=off)
        label = f"{_DAY_SHORT_IT[target.weekday()]} {target.strftime('%d/%m')}"
        result.append((target.isoformat(), label))
    return result


def build_plan_overview_payload() -> dict[str, Any]:
    """
    Serializza deterministicamente tutti i piani attivi (CORSA_10K, PALESTRA, VOLPE_2, CYCLETTE_Z2)
    con metadati fase, settimana, giorno, sommario e step_blocks compatti per l'UI Android `Coach`.
    """
    plans_out: list[dict[str, Any]] = []

    # 1. CORSA_10K (W1..W13)
    corsa_weeks: list[dict[str, Any]] = []
    for w_num in sorted(CORSA_10K_WEEK_CONFIG.keys()):
        w_cfg = CORSA_10K_WEEK_CONFIG[w_num]
        sessions: list[dict[str, Any]] = []
        if w_cfg.get("mar"):
            mar = w_cfg["mar"]
            wu_m = max(1, round(mar.get("warmup_sec", 300) / 60))
            main_m = max(1, round(mar.get("main_sec", 1800) / 60))
            cd_m = max(1, round(mar.get("cooldown_sec", 300) / 60))
            blocks = [
                {"kind": "warmup", "duration_min": wu_m, "intensity": 0.35, "label": "Risc"},
                {"kind": "interval", "duration_min": main_m, "intensity": 0.65, "label": "Z2"},
            ]
            if mar.get("strides_reps", 0) > 0:
                blocks.append({"kind": "interval", "duration_min": 4, "intensity": 0.90, "label": "Allunghi"})
            blocks.append({"kind": "cooldown", "duration_min": cd_m, "intensity": 0.25, "label": "Defat"})
            sessions.append({
                "plan": "CORSA_10K",
                "week": w_num,
                "seduta": "MAR",
                "day_of_week": "TUE",
                "sport_type": "running",
                "title": f"Corsa 10K W{w_num} · Martedì",
                "summary": mar.get("summary", ""),
                "est_duration_min": sum(b["duration_min"] for b in blocks),
                "step_blocks": blocks,
            })
        if w_cfg.get("dom"):
            dom = w_cfg["dom"]
            wu_m = max(1, round(dom.get("warmup_sec", 300) / 60))
            cd_m = max(1, round(dom.get("cooldown_sec", 300) / 60))
            blocks = [{"kind": "warmup", "duration_min": wu_m, "intensity": 0.35, "label": "Risc"}]
            if dom.get("main_sec"):
                main_m = max(1, round(dom["main_sec"] / 60))
                blocks.append({"kind": "interval", "duration_min": main_m, "intensity": 0.62, "label": "Lungo Z2"})
            else:
                # fallback generico per settimane strutturate
                main_m = max(25, round(dom.get("total_sec", 2700) / 60) - wu_m - cd_m)
                is_tempo = "soglia" in dom.get("summary", "").lower() or "tempo" in dom.get("summary", "").lower()
                blocks.append({"kind": "interval", "duration_min": main_m, "intensity": 0.80 if is_tempo else 0.65, "label": "Lavoro"})
            blocks.append({"kind": "cooldown", "duration_min": cd_m, "intensity": 0.25, "label": "Defat"})
            sessions.append({
                "plan": "CORSA_10K",
                "week": w_num,
                "seduta": "DOM",
                "day_of_week": "SUN",
                "sport_type": "running",
                "title": f"Lungo 10K W{w_num} · Domenica",
                "summary": dom.get("summary", ""),
                "est_duration_min": sum(b["duration_min"] for b in blocks),
                "step_blocks": blocks,
            })
        corsa_weeks.append({
            "week": w_num,
            "phase": w_cfg.get("phase", "BASE"),
            "label": w_cfg.get("label", f"W{w_num}"),
            "short": w_cfg.get("short", ""),
            "is_deload": bool(w_cfg.get("is_deload", False)),
            "sessions": sessions,
        })
    plans_out.append({
        "plan": "CORSA_10K",
        "title": "Corsa 10K",
        "total_weeks": len(corsa_weeks),
        "goal_pace_phase1": "6:15/km",
        "goal_pace_phase2": "6:00/km",
        "weeks": corsa_weeks,
    })

    # 2. PALESTRA (W1..W8, Lun/Mer/Ven)
    palestra_weeks: list[dict[str, Any]] = []
    for w_num in sorted(WEEK_CONFIG.keys()):
        w_cfg = WEEK_CONFIG[w_num]
        is_deload = bool(w_cfg.get("is_deload", False))
        sessions = []
        for s_code, dow, s_title in (
            ("A", "MON", "Seduta A · Spinta/Lower"),
            ("B", "WED", "Seduta B · Tirata/Upper"),
            ("C", "FRI", "Seduta C · Full Body"),
        ):
            blocks = [
                {"kind": "warmup", "duration_min": 8, "intensity": 0.35, "label": "Mobilità"},
                {"kind": "interval", "duration_min": 22 if is_deload else 30, "intensity": 0.60 if is_deload else 0.78, "label": "Forza"},
                {"kind": "recovery", "duration_min": 8, "intensity": 0.30, "label": "Recupero"},
                {"kind": "interval", "duration_min": 10, "intensity": 0.55, "label": "Core"},
                {"kind": "cooldown", "duration_min": 5, "intensity": 0.25, "label": "Defat"},
            ]
            sessions.append({
                "plan": "PALESTRA",
                "week": w_num,
                "seduta": s_code,
                "day_of_week": dow,
                "sport_type": "strength_training",
                "title": f"{s_title} (W{w_num})",
                "summary": w_cfg.get("dose_str", ""),
                "est_duration_min": sum(b["duration_min"] for b in blocks),
                "step_blocks": blocks,
            })
        palestra_weeks.append({
            "week": w_num,
            "phase": "SCARICO" if is_deload else "CARICO",
            "label": w_cfg.get("label", f"W{w_num}"),
            "short": w_cfg.get("short", ""),
            "is_deload": is_deload,
            "sessions": sessions,
        })
    plans_out.append({
        "plan": "PALESTRA",
        "title": "Palestra Forza",
        "total_weeks": len(palestra_weeks),
        "weeks": palestra_weeks,
    })

    # 3. VOLPE_2 (W1..W8, Mar/Gio)
    volpe2_weeks: list[dict[str, Any]] = []
    for w_num in sorted(VOLPE_2_WEEK_CONFIG.keys()):
        w_cfg = VOLPE_2_WEEK_CONFIG[w_num]
        is_deload = bool(w_cfg.get("is_deload", False))
        sessions = []
        for s_code, dow, key_name in (("A", "TUE", "a"), ("B", "THU", "b")):
            spec = w_cfg[key_name]
            is_sled = spec.get("kind") == "sled_sprint"
            blocks = [
                {"kind": "warmup", "duration_min": 12, "intensity": 0.35, "label": "Risc"},
                {"kind": "interval", "duration_min": 18 if is_deload else 24, "intensity": 0.88 if is_sled else 0.78, "label": "Traino" if is_sled else "Ripetute"},
                {"kind": "recovery", "duration_min": 6, "intensity": 0.30, "label": "Rec"},
                {"kind": "cooldown", "duration_min": 6, "intensity": 0.25, "label": "Defat"},
            ]
            sessions.append({
                "plan": "VOLPE_2",
                "week": w_num,
                "seduta": s_code,
                "day_of_week": dow,
                "sport_type": "strength_training" if is_sled else ("cardio_training" if s_code == "A" else "running"),
                "title": f"Team Volpe 2 · {s_code} (W{w_num})",
                "summary": f"{spec.get('obiettivo', '')}: {spec.get('dose_str', '')}",
                "est_duration_min": sum(b["duration_min"] for b in blocks),
                "step_blocks": blocks,
            })
        volpe2_weeks.append({
            "week": w_num,
            "phase": w_cfg.get("phase", "CARICO"),
            "label": w_cfg.get("label", f"W{w_num}"),
            "short": w_cfg.get("short", ""),
            "is_deload": is_deload,
            "sessions": sessions,
        })
    plans_out.append({
        "plan": "VOLPE_2",
        "title": "Team Volpe 2",
        "total_weeks": len(volpe2_weeks),
        "weeks": volpe2_weeks,
    })

    # 4. CYCLETTE_Z2 (W1..W13, post-palestra)
    cy_weeks: list[dict[str, Any]] = []
    for w_num in sorted(CYCLETTE_Z2_WEEK_CONFIG.keys()):
        w_cfg = CYCLETTE_Z2_WEEK_CONFIG[w_num]
        wu_m = max(1, round(w_cfg.get("warmup_sec", 120) / 60))
        main_m = max(1, round(w_cfg.get("main_sec", 900) / 60))
        cd_m = max(1, round(w_cfg.get("cooldown_sec", 180) / 60))
        blocks = [
            {"kind": "warmup", "duration_min": wu_m, "intensity": 0.30, "label": "Risc"},
            {"kind": "interval", "duration_min": main_m, "intensity": 0.58, "label": "Z2 Agile"},
            {"kind": "cooldown", "duration_min": cd_m, "intensity": 0.25, "label": "Defat"},
        ]
        cy_weeks.append({
            "week": w_num,
            "phase": w_cfg.get("phase", "Z2"),
            "label": w_cfg.get("label", f"W{w_num}"),
            "short": w_cfg.get("summary", ""),
            "is_deload": bool(w_cfg.get("is_deload", False)),
            "sessions": [{
                "plan": "CYCLETTE_Z2",
                "week": w_num,
                "seduta": "CYCLETTE",
                "day_of_week": "MON",
                "sport_type": "cycling",
                "title": f"Cyclette Z2 W{w_num}",
                "summary": w_cfg.get("summary", ""),
                "est_duration_min": sum(b["duration_min"] for b in blocks),
                "step_blocks": blocks,
            }],
        })
    plans_out.append({
        "plan": "CYCLETTE_Z2",
        "title": "Cyclette Z2",
        "total_weeks": len(cy_weeks),
        "weeks": cy_weeks,
    })

    return {
        "schema_version": 1,
        "primary_plan": "CORSA_10K",
        "goal_title": "10K Primavera",
        "goal_target_time": "1:00:00",
        "goal_target_pace": "6:00/km",
        "plans": plans_out,
    }
