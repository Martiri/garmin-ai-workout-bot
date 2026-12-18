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
                hr_zone=w_info.get("hr_zone", 2),
                notes=(
                    f"LAVORO PRINCIPALE ({w_info['phase']}): {w_info['reps']} × {w_info['distance_m']} m (Totale: {w_info['total_vol']}) | "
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
            reps=15,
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
                f"TRAINO PESANTE ({w_info['phase']}): {w_info['reps']} × 15 m Traino con slitta (15 rip = 15 metri) | "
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


# Configurazione del Piano 13 Settimane: CORSA 10K (28 Dicembre 2026 - 28 Marzo 2027)
# Obiettivo: 10 km a ~6:00/km con FC controllata in concurrent training (Palestra Lun/Mer/Ven + Volpe Gio + Sab Riposo)
CORSA_10K_WEEK_CONFIG: dict[int, dict[str, Any]] = {
    1: {
        "label": "W1 - Base Aerobica Introduttiva",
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
        "label": "W2 - Base Aerobica Progressiva",
        "short": "W2 Base (Mar 38'+4x60m | Dom 45' Z2)",
        "phase": "M1 BASE",
        "is_deload": False,
        "mar": {
            "warmup_sec": 300,
            "main_sec": 2280,
            "strides_reps": 4,
            "strides_m": 60,
            "cooldown_sec": 300,
            "summary": "38' Z2 + 4×60m allunghi fluidi",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2700,
            "cooldown_sec": 300,
            "summary": "45' Z2 rigorosa",
        },
    },
    3: {
        "label": "W3 - Base Aerobica Consolidamento",
        "short": "W3 Base (Mar 40'+4x80m | Dom 50' Z2)",
        "phase": "M1 BASE",
        "is_deload": False,
        "mar": {
            "warmup_sec": 300,
            "main_sec": 2400,
            "strides_reps": 4,
            "strides_m": 80,
            "cooldown_sec": 300,
            "summary": "40' Z2 continua + 4×80m allunghi fluidi",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3000,
            "cooldown_sec": 300,
            "summary": "50' Z2 continua",
        },
    },
    4: {
        "label": "W4 - Scarico 1 + Checkpoint 1",
        "short": "W4 Scarico (Mar 30'+4x60m | Dom 35' Z2)",
        "phase": "SCARICO 1",
        "is_deload": True,
        "mar": {
            "warmup_sec": 300,
            "main_sec": 1800,
            "strides_reps": 4,
            "strides_m": 60,
            "cooldown_sec": 300,
            "summary": "30' Z2 facile + 4×60m allunghi fluidi",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2100,
            "cooldown_sec": 300,
            "summary": "35' Z2 facile (Checkpoint 1 passo/FC vs W1)",
        },
    },
    5: {
        "label": "W5 - Volume & Economia",
        "short": "W5 Vol/Econ (Mar 4x3' Z3 | Dom 55' Z2)",
        "phase": "M2 VOLUME",
        "is_deload": False,
        "mar": {
            "warmup_sec": 720,
            "interval_reps": 4,
            "interval_sec": 180,
            "interval_rest_sec": 120,
            "interval_hr_zone": 3,
            "interval_pace_note": "~6:25–6:35/km (Z3 bassa controllata)",
            "cooldown_sec": 480,
            "summary": "12' Z2 + 4×3' Z3 bassa (rec 2' Z2) + 8' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3300,
            "cooldown_sec": 300,
            "summary": "55' Z2 continua",
        },
    },
    6: {
        "label": "W6 - Volume & Economia",
        "short": "W6 Vol/Econ (Mar 5x3' Z3 | Dom 60' Z2)",
        "phase": "M2 VOLUME",
        "is_deload": False,
        "mar": {
            "warmup_sec": 720,
            "interval_reps": 5,
            "interval_sec": 180,
            "interval_rest_sec": 120,
            "interval_hr_zone": 3,
            "interval_pace_note": "~6:20–6:30/km (Z3 bassa controllata)",
            "cooldown_sec": 480,
            "summary": "12' Z2 + 5×3' Z3 bassa (rec 2' Z2) + 8' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3600,
            "cooldown_sec": 300,
            "summary": "60' Z2 continua",
        },
    },
    7: {
        "label": "W7 - Volume & Economia",
        "short": "W7 Vol/Econ (Mar 4x4' Z3 | Dom 65' Z2)",
        "phase": "M2 VOLUME",
        "is_deload": False,
        "mar": {
            "warmup_sec": 720,
            "interval_reps": 4,
            "interval_sec": 240,
            "interval_rest_sec": 120,
            "interval_hr_zone": 3,
            "interval_pace_note": "~6:15–6:25/km (Z3 bassa controllata)",
            "cooldown_sec": 480,
            "summary": "12' Z2 + 4×4' Z3 bassa (rec 2' Z2) + 8' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3900,
            "cooldown_sec": 300,
            "summary": "65' Z2 continua",
        },
    },
    8: {
        "label": "W8 - Scarico 2 Tendineo",
        "short": "W8 Scarico (Mar 30'+4x80m | Dom 40' Z2)",
        "phase": "SCARICO 2",
        "is_deload": True,
        "mar": {
            "warmup_sec": 300,
            "main_sec": 1800,
            "strides_reps": 4,
            "strides_m": 80,
            "cooldown_sec": 300,
            "summary": "30' Z2 facile + 4×80m allunghi fluidi",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2400,
            "cooldown_sec": 300,
            "summary": "40' Z2 facile (consolidamento tendineo)",
        },
    },
    9: {
        "label": "W9 - Specifico 10K + Checkpoint 2",
        "short": "W9 Spec (Mar 3x8' @6:05-6:15 | Dom 65' Z2)",
        "phase": "M3 SPECIFICO",
        "is_deload": False,
        "mar": {
            "warmup_sec": 600,
            "interval_reps": 3,
            "interval_sec": 480,
            "interval_rest_sec": 180,
            "pace_fast": "6:05",
            "pace_slow": "6:15",
            "interval_pace_note": "6:05–6:15/km (ritmo target controllato)",
            "cooldown_sec": 300,
            "summary": "10' Z2 + 3×8' @6:05–6:15/km (rec 3' Z2) + 5' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3900,
            "cooldown_sec": 300,
            "summary": "65' Z2 (Checkpoint 2 conferma target 10K)",
        },
    },
    10: {
        "label": "W10 - Specifico 10K",
        "short": "W10 Spec (Mar 3x9' @6:00-6:10 | Dom 70' Z2)",
        "phase": "M3 SPECIFICO",
        "is_deload": False,
        "mar": {
            "warmup_sec": 600,
            "interval_reps": 3,
            "interval_sec": 540,
            "interval_rest_sec": 180,
            "pace_fast": "6:00",
            "pace_slow": "6:10",
            "interval_pace_note": "6:00–6:10/km (ritmo target 10K)",
            "cooldown_sec": 300,
            "summary": "10' Z2 + 3×9' @6:00–6:10/km (rec 3' Z2) + 5' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 4200,
            "cooldown_sec": 300,
            "summary": "70' Z2 continua",
        },
    },
    11: {
        "label": "W11 - Picco Specifico 10K",
        "short": "W11 Picco (Mar 2x12' @6:00 | Dom 60'+15')",
        "phase": "M3 PICCO",
        "is_deload": False,
        "mar": {
            "warmup_sec": 600,
            "interval_reps": 2,
            "interval_sec": 720,
            "interval_rest_sec": 180,
            "pace_fast": "5:55",
            "pace_slow": "6:05",
            "interval_pace_note": "6:00/km (range 5:55–6:05/km)",
            "cooldown_sec": 480,
            "summary": "10' Z2 + 2×12' @6:00/km (rec 3' Z2) + 8' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 3600,
            "finish_z3_sec": 900,
            "cooldown_sec": 300,
            "summary": "60' Z2 + 15' finali Z3 bassa (solo se semaforo Verde)",
        },
    },
    12: {
        "label": "W12 - Tapering Pre-Test",
        "short": "W12 Tapering (Mar 3x3' @6:00 | Dom 45' Z2)",
        "phase": "TAPERING",
        "is_deload": True,
        "mar": {
            "warmup_sec": 600,
            "interval_reps": 3,
            "interval_sec": 180,
            "interval_rest_sec": 120,
            "pace_fast": "5:55",
            "pace_slow": "6:05",
            "interval_pace_note": "6:00/km (richiamo brillante senza fatica)",
            "cooldown_sec": 600,
            "summary": "10' Z2 + 3×3' @6:00/km (rec 2' Z2) + 10' defat",
        },
        "dom": {
            "warmup_sec": 300,
            "main_sec": 2700,
            "cooldown_sec": 300,
            "summary": "45' Z2 facile (scarico pre-test)",
        },
    },
    13: {
        "label": "W13 - Settimana Test 10K",
        "short": "W13 Test 10K (Mar 25'+4x60m | Dom Test 10 km)",
        "phase": "TEST 10K",
        "is_deload": True,
        "mar": {
            "warmup_sec": 300,
            "main_sec": 1500,
            "strides_reps": 4,
            "strides_m": 60,
            "cooldown_sec": 300,
            "summary": "25' Z2 facilissimi + 4×60m allunghi fluidi",
        },
        "dom": {
            "warmup_sec": 600,
            "test_distance_m": 10000,
            "pace_fast": "5:55",
            "pace_slow": "6:15",
            "cooldown_sec": 300,
            "summary": "Test 10 km (partenza 6:10/km, progressione a 6:00/km)",
        },
    },
}


def build_corsa_10k_workout(seduta: str = "MAR", week: int = 1) -> WorkoutProposal:
    """
    Costruisce il WorkoutProposal di corsa (`sport_type="running"`) per il piano
    CORSA_10K (W1..W13, Dicembre 2026 - Marzo 2027), supportando:
    - `MAR` (Martedì, 40-50 min: base Z2 + allunghi fluidi, variazioni Z3 o blocchi ritmo 10K)
    - `DOM` (Domenica, 60-75 min: lungo aerobico Z2 o Test 10 km in W13).
    """
    s_key = (seduta or "MAR").strip().upper()
    if s_key not in ("MAR", "DOM"):
        s_key = "MAR"

    w_num = max(1, min(13, int(week)))
    w_info = CORSA_10K_WEEK_CONFIG[w_num]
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
    elif "test_distance_m" in spec:
        items.append(
            _make_empty_item(
                item_type="interval",
                distance_meters=float(spec["test_distance_m"]),
                pace_min_per_km_fast=spec.get("pace_fast", ""),
                pace_min_per_km_slow=spec.get("pace_slow", ""),
                notes=(
                    "TEST 10 KM: Parti controllato (~6:10/km primi 3 km), "
                    "stabilizza a 6:00-6:05/km dal 4° al 7° km, chiudi in progressione solo se FC e tecnica restano pulite."
                ),
            )
        )
    else:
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
                        f"PROGRESSIONE FINALE Z3 BASSA ({spec['finish_z3_sec'] // 60} min) | "
                        "SOLO con semaforo HRV Verde e tecnica pulita; altrimenti resta in Z2."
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


def detect_coach_seduta_from_name(workout_name: str) -> Optional[tuple[str, int]]:
    """
    Rileva se il nome di un allenamento appartiene al programma del preparatore:
    - 'A', 'B', 'C' per le sedute di palestra (W1..W8)
    - 'VOLPE' per il piano di 9 settimane Corsa e traino Volpe (W1..W9)
    - 'CORSA_10K_MAR' / 'CORSA_10K_DOM' per il piano Corsa 10K (W1..W13)
    Restituisce (seduta_code, current_week).
    """
    name_up = (workout_name or "").upper()
    if "CORSA 10K" in name_up or "LUNGO 10K" in name_up:
        m_c = re.search(r"\bW(1[0-3]|[1-9])\b", name_up)
        week_c = int(m_c.group(1)) if m_c else 1
        sed_c = "CORSA_10K_DOM" if ("LUNGO" in name_up or "DOMENICA" in name_up) else "CORSA_10K_MAR"
        return sed_c, week_c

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
