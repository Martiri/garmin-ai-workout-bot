"""
Modulo AI (Gemini 3.8 Flash / 3.5 Flash-Lite via google-genai SDK) per analizzare foto e testi di allenamento,
mappare gli esercizi sui 1548 codici ufficiali Garmin Connect tramite ricerca intelligente e validazione locale,
gestire schede multi-giorno, chiedere eventuali tempi di recupero mancanti e applicare modifiche conversazionali.
"""
from __future__ import annotations

import base64
import difflib
import mimetypes
import os
import re
from pathlib import Path
from typing import Optional

from google import genai
from google.genai import types
import httpx
from garmin_core.workout_schema import (
    AIAnalysisResult,
    WorkoutProposal,
    load_garmin_exercises,
)

PRIMARY_MODEL = "gemini-3.5-flash-lite"
FALLBACK_MODEL = "gemini-3.8-flash"


# Mappa prioritaria dei fondamentali da palestra in italiano -> (CODICE_CATEGORIA, CODICE_ESERCIZIO) ufficiale Garmin.
# Evita gli errori dovuti alle traduzioni italiane bizzarre nel database Garmin (es. BARBELL_BACK_SQUAT tradotto "Squat Schiena"
# mentre BARBELL_JUMP_SQUAT è tradotto "Squat con Bilanciere", o ROMANIAN_DEADLIFT tradotto "Stacco da terra (bilanciere)").
CANONICAL_IT_ALIASES: list[tuple[tuple[str, ...], str, str]] = [
    # Squat e Gambe
    (("squat bilanciere", "squat con bilanciere", "back squat bilanciere", "back squat con bilanciere", "barbell back squat", "barbell squat"), "SQUAT", "BARBELL_BACK_SQUAT"),
    (("front squat bilanciere", "squat frontale con bilanciere", "front squat"), "SQUAT", "BARBELL_FRONT_SQUAT"),
    (("goblet squat", "squat goblet"), "SQUAT", "GOBLET_SQUAT"),
    (("sumo squat", "squat sumo"), "SQUAT", "SUMO_SQUAT"),
    (("squat manubri", "squat con manubri", "squat con manubrio", "dumbbell squat"), "SQUAT", "DUMBBELL_SQUAT"),
    (("squat con salto e bilanciere", "barbell jump squat"), "PLYO", "BARBELL_JUMP_SQUAT"),
    (("squat jump", "jump squat", "squat con salto", "squat pliometrico", "salti sul posto", "salto sul posto"), "PLYO", "JUMP_SQUAT"),
    (("squat a corpo libero", "air squat", "piegamenti sulle gambe"), "SQUAT", "SQUAT"),
    (("pressa", "pressa 45", "pressa 45°", "leg press", "pressa orizzontale", "pressa gambe"), "SQUAT", "LEG_PRESS"),
    (("estensioni gamba con elastico", "estensione gamba con elastico", "banded leg extension"), "BANDED_EXERCISES", "LEG_EXTENSION"),
    (("spingi giù forte con una gamba", "elastico attaccato a spalliera", "estensione anca con elastico", "banded hip extension"), "BANDED_EXERCISES", "HIP_EXTENSION"),
    (("leg extension", "estensione gambe", "estensioni delle gambe", "estensione quadricipiti"), "CRUNCH", "LEG_EXTENSIONS"),
    (("leg curl con", "weighted leg curl", "leg curl con sovraccarico"), "LEG_CURL", "WEIGHTED_LEG_CURL"),
    (("leg curl", "femorali alla macchina", "seated leg curl", "lying leg curl", "curl femorali", "piegamenti delle gambe"), "LEG_CURL", "LEG_CURL"),
    (("good morning",), "LEG_CURL", "GOOD_MORNING"),
    # Stacchi (Deadlift)
    (("stacchi rumeni con manubri", "stacco rumeno manubri", "rdl manubri", "romanian deadlift dumbbell"), "DEADLIFT", "DUMBBELL_STRAIGHT_LEG_DEADLIFT"),
    (("stacco rumeno gamba singola", "stacchi rumeni a una gamba", "single leg rdl"), "DEADLIFT", "SINGLE_LEG_ROMANIAN_DEADLIFT_WITH_DUMBBELL"),
    (("stacchi rumeni", "stacco rumeno", "stacco alla rumena", "romanian deadlift", "rdl", "stacchi a gambe tese", "stacco gambe tese"), "DEADLIFT", "ROMANIAN_DEADLIFT"),
    (("stacco sumo", "stacchi sumo", "sumo deadlift"), "DEADLIFT", "SUMO_DEADLIFT"),
    (("trap bar deadlift", "stacco trap bar", "stacco quadra bar"), "DEADLIFT", "TRAP_BAR_DEADLIFT"),
    (("stacco da terra", "stacchi da terra", "stacco bilanciere", "deadlift", "barbell deadlift"), "DEADLIFT", "BARBELL_DEADLIFT"),
    # Affondi e Glutei
    (("squat bulgaro", "affondi bulgari", "affondo bulgaro", "bulgarian split squat"), "LUNGE", "DUMBBELL_BULGARIAN_SPLIT_SQUAT"),
    (("affondi con manubri", "affondo con manubri", "dumbbell lunge", "affondi camminati"), "LUNGE", "DUMBBELL_LUNGE"),
    (("affondi con bilanciere", "affondo bilanciere", "barbell lunge"), "LUNGE", "BARBELL_LUNGE"),
    (("affondi", "affondo", "lunge"), "LUNGE", "LUNGE"),
    (("hip thrust", "hip thrust bilanciere", "spinta bacino su panca"), "HIP_RAISE", "BARBELL_HIP_THRUST_WITH_BENCH"),
    (("ponti lunghi su due panche", "ponte su panca a una gamba", "single leg hip raise with foot on bench"), "HIP_RAISE", "SINGLE_LEG_HIP_RAISE_WITH_FOOT_ON_BENCH"),
    (("ponte glutei", "glute bridge", "ponti glutei", "ponte per glutei", "sollevamento del bacino"), "HIP_RAISE", "HIP_RAISE"),
    # Polpacci
    (("calf raise seduto", "polpacci seduto", "seated calf raise", "calf machine seduto"), "CALF_RAISE", "SEATED_CALF_RAISE"),
    (("calf raise", "polpacci in piedi", "standing calf raise", "polpacci", "sollevamento polpacci"), "CALF_RAISE", "STANDING_CALF_RAISE"),
    # Petto
    (("panca piana", "panca piana bilanciere", "distensioni su panca piana", "bench press", "barbell bench press"), "BENCH_PRESS", "BARBELL_BENCH_PRESS"),
    (("panca inclinata bilanciere", "distensioni panca inclinata bilanciere", "incline bench press"), "BENCH_PRESS", "INCLINE_BARBELL_BENCH_PRESS"),
    (("panca inclinata manubri", "spinte manubri panca inclinata", "distensioni manubri inclinata"), "BENCH_PRESS", "INCLINE_DUMBBELL_BENCH_PRESS"),
    (("spinte manubri panca piana", "panca piana manubri", "distensioni manubri", "dumbbell bench press"), "BENCH_PRESS", "DUMBBELL_BENCH_PRESS"),
    (("croci manubri", "croci con manubri", "aperture manubri", "dumbbell fly"), "FLYE", "DUMBBELL_FLYE"),
    (("croci ai cavi", "cavi incrociati", "cable crossover"), "FLYE", "CABLE_CROSSOVER"),
    (("piegamenti sulle braccia", "piegamenti", "flessioni", "push up", "push-up"), "PUSH_UP", "PUSH_UP"),
    # Dorso e Lombari
    (("lat machine", "lat pulldown", "tirate al lat machine"), "PULL_UP", "LAT_PULLDOWN"),
    (("trazioni presa supina", "chin up", "chin-up"), "PULL_UP", "CHIN_UP"),
    (("trazioni", "trazioni alla sbarra", "pull up", "pull-up"), "PULL_UP", "PULL_UP"),
    (("rematore bilanciere", "rematore con bilanciere", "barbell row", "bent over row"), "ROW", "BENT_OVER_ROW_WITH_BARBELL"),
    (("rematore manubrio", "rematore con manubrio", "rematore manubri", "dumbbell row"), "ROW", "ONE_ARM_BENT_OVER_ROW"),
    (("pulley", "pulley basso", "rematore al cavo", "seated cable row"), "ROW", "SEATED_CABLE_ROW"),
    (("face pull", "face pulls"), "ROW", "FACE_PULL"),
    (("panca romana", "estensione schiena a una gamba"), "HYPEREXTENSION", "SINGLE_LEG_BACK_EXTENSION"),
    (("iperestensioni", "hyperextension"), "HYPEREXTENSION", "HYPEREXTENSION"),
    # Spalle
    (("military press", "lento avanti", "lento avanti bilanciere", "overhead press", "barbell shoulder press"), "SHOULDER_PRESS", "MILITARY_PRESS"),
    (("shoulder press manubri", "lento manubri", "spinte spalle manubri", "dumbbell shoulder press"), "SHOULDER_PRESS", "DUMBBELL_SHOULDER_PRESS"),
    (("arnold press",), "SHOULDER_PRESS", "ARNOLD_PRESS"),
    (("alzate laterali", "lateral raise", "alzata laterale"), "LATERAL_RAISE", "DUMBBELL_LATERAL_RAISE"),
    (("alzate frontali", "front raise"), "LATERAL_RAISE", "FRONT_RAISE"),
    (("alzate posteriori", "rear delt", "croci inverse"), "LATERAL_RAISE", "BENT_OVER_LATERAL_RAISE"),
    # Braccia
    (("curl bilanciere", "bicipiti bilanciere", "barbell curl"), "CURL", "BARBELL_BICEPS_CURL"),
    (("curl bilanciere ez", "curl ez", "ez bar curl"), "CURL", "STANDING_EZ_BAR_BICEPS_CURL"),
    (("hammer curl", "curl a martello"), "CURL", "DUMBBELL_HAMMER_CURL"),
    (("curl manubri", "bicipiti manubri", "dumbbell curl"), "CURL", "STANDING_DUMBBELL_BICEPS_CURL"),
    (("curl al cavo", "bicipiti ai cavi", "cable curl"), "CURL", "CABLE_BICEPS_CURL"),
    (("pushdown", "tricipiti ai cavi", "spinte in basso", "triceps pushdown", "rope pushdown"), "TRICEPS_EXTENSION", "TRICEPS_PRESSDOWN"),
    (("french press", "skull crusher", "estensioni tricipiti bilanciere ez"), "TRICEPS_EXTENSION", "LYING_EZ_BAR_TRICEPS_EXTENSION"),
    (("dip", "dip alle parallele", "dips"), "TRICEPS_EXTENSION", "BODY_WEIGHT_DIP"),
    # Core e Addominali
    (("plank rovesciato", "plank inverso", "reverse plank", "lying reverse plank"), "PLANK", "LYING_REVERSE_PLANK"),
    (("plank laterale", "spinte con anca"), "PLANK", "SIDE_PLANK_LIFT"),
    (("isometriche laterali appoggiato a panca", "side plank con piedi su panca", "side plank with feet on bench"), "PLANK", "SIDE_PLANK_WITH_FEET_ON_BENCH"),
    (("plank zavorrato", "plank con disco", "plank con sovraccarico", "plank con peso", "weighted plank"), "PLANK", "WEIGHTED_PLANK"),
    (("side plank",), "PLANK", "SIDE_PLANK"),
    (("mountain climber incrociato", "cross-body mountain climber", "cross body mountain climber", "ginocchia al gomito opposto"), "PLANK", "CROSS_BODY_MOUNTAIN_CLIMBER"),
    (("mountain climber",), "PLANK", "MOUNTAIN_CLIMBER"),
    (("plank", "tenuta plank"), "PLANK", "PLANK"),
    (("rotazioni ai cavi in ginocchio", "kneeling rotational chop", "woodchop in ginocchio"), "CHOP", "KNEELING_ROTATIONAL_CHOP"),
    (("rotazioni ai cavi in piedi", "woodchop", "cable woodchop", "taglialegna"), "CHOP", "CABLE_WOODCHOP"),
    (("inclinazioni ai cavi in ginocchio", "crunch obliquo ai cavi", "kneeling oblique cable crunch"), "CRUNCH", "KNEELING_OBLIQUE_CABLE_CRUNCH"),
    (("flessioni del tronco in piedi ai cavi", "crunch ai cavi in piedi", "standing cable crunch"), "CRUNCH", "STANDING_CABLE_CRUNCH"),
    (("crunch a bicicletta", "bicycle crunch"), "CRUNCH", "BICYCLE_CRUNCH"),
    (("reverse crunch", "crunch inverso"), "CRUNCH", "REVERSE_CRUNCH"),
    (("hollow hold", "hollow rock", "barchetta"), "CRUNCH", "HOLLOW_ROCK"),
    (("v-up", "v up", "chiusure a libro", "chiuditi a v"), "SIT_UP", "V_UP"),
    (("crunch", "addominali crunch"), "CRUNCH", "CRUNCH"),
    (("hanging leg raise", "gambe alla sbarra", "alza le gambe dritte"), "LEG_RAISE", "HANGING_LEG_RAISE"),
    (("leg raise", "sollevamento gambe", "alzate gambe"), "LEG_RAISE", "LYING_STRAIGHT_LEG_RAISE"),
    (("russian twist",), "CORE", "RUSSIAN_TWIST"),
    (("ab wheel", "ab roller", "ruota addominali"), "CORE", "KNEELING_AB_WHEEL"),
]


def build_relevant_exercises_subset(query_text: str, max_items: int = 260) -> str:
    """
    Costruisce il catalogo di esercizi Garmin più pertinenti al testo della scheda
    (includendo sempre i fondamentali da palestra + il nome inglese originale così
    Gemini non viene ingannato dalle traduzioni italiane ambigue di Garmin).
    """
    all_ex = load_garmin_exercises()
    if not all_ex:
        return ""

    by_cat_code = {(e["codice_categoria"], e["codice_esercizio"]): e for e in all_ex}

    # 1. Includiamo SEMPRE tutti gli esercizi fondamentali della mappa canonica
    pinned: list[dict] = []
    seen_keys: set[tuple[str, str]] = set()
    for _, cat, code in CANONICAL_IT_ALIASES:
        if (cat, code) in by_cat_code and (cat, code) not in seen_keys:
            pinned.append(by_cat_code[(cat, code)])
            seen_keys.add((cat, code))

    # 2. Ricerca lessicale sul testo estratto (OCR + messaggio utente)
    words = set(re.findall(r"[a-zA-Zàèéìòù]{3,}", (query_text or "").lower()))
    stopwords = {"con", "per", "una", "uno", "del", "della", "delle", "dei", "degli", "alla", "alle", "nel", "nella", "min", "sec", "serie", "rip", "recupero", "note", "tecniche", "esercizio", "forza", "palestra", "tipo"}
    words = words - stopwords

    scored: list[tuple[float, dict]] = []
    for ex in all_ex:
        key = (ex.get("codice_categoria", ""), ex.get("codice_esercizio", ""))
        if key in seen_keys:
            continue
        code = ex.get("codice_esercizio", "")
        if "WHEELCHAIR" in code:
            continue

        it_name = ex.get("nome_italiano", "")
        en_name = ex.get("nome_inglese", "")
        cat = ex.get("codice_categoria", "")
        blob = f"{it_name} {en_name} {cat} {code.replace('_', ' ')}".lower()
        blob_tokens = set(re.findall(r"[a-zA-Zàèéìòù]{3,}", blob))

        score = 0.0
        for w in words:
            if w in blob_tokens:
                score += 15.0
            elif len(w) >= 4 and w in blob:
                score += 6.0

        # Penalizziamo varianti molto esotiche se non menzionate esplicitamente
        for exotic in ("swiss_ball", "bosu", "sliding", "towel", "sled", "tire", "ruck", "battle_rope", "sandbag"):
            if exotic in code.lower() and exotic.replace("_", " ") not in (query_text or "").lower():
                score -= 8.0

        if score > 0:
            scored.append((score, ex))

    scored.sort(key=lambda x: (-x[0], len(x[1].get("codice_esercizio", ""))))
    selected = pinned + [x[1] for x in scored[: max(0, max_items - len(pinned))]]

    lines = ["FORMATO: CODICE_CATEGORIA | CODICE_ESERCIZIO | Nome Italiano (English Name)"]
    for ex in selected:
        lines.append(
            f"{ex['codice_categoria']} | {ex['codice_esercizio']} | {ex['nome_italiano']} ({ex['nome_inglese']})"
        )
    return "\n".join(lines)


def validate_and_snap_garmin_exercises(proposal: Optional[WorkoutProposal]) -> None:
    """
    Verifica e corregge ogni esercizio rispetto al database ufficiale dei 1548 esercizi Garmin:
    1. Applica le regole anti-allucinazione per correggere le traduzioni Garmin ambigue (es. BARBELL_JUMP_SQUAT,
       V_UP confuso con CRUNCH, KNEELING_ROTATIONAL_CHOP confuso con CABLE_SIDE_BEND, ecc.).
    2. Verifica l'esistenza esatta di (category, exercise_name) o exercise_name nel catalogo Garmin.
    3. Se il codice non è valido, applica un matching intelligente su token inglesi + italiani.
    """
    if not proposal:
        return
    all_ex = load_garmin_exercises()
    if not all_ex:
        return

    by_cat_code = {(e["codice_categoria"], e["codice_esercizio"]): e for e in all_ex}
    by_code = {e["codice_esercizio"]: e for e in all_ex}

    for item in proposal.items:
        if item.item_type != "exercise_sets":
            continue

        cat = (item.category or "").strip().upper()
        code = (item.exercise_name or "").strip().upper()
        disp = (item.exercise_display_it or "").strip()
        notes = (item.notes or "").strip()
        context_text = f"{disp} {notes}".lower()

        # --- Regole anti-allucinazione sui falsi amici del catalogo Garmin ---
        # 1. BARBELL_JUMP_SQUAT: in Garmin è tradotto "Squat con Bilanciere", ma è uno squat pliometrico con bilanciere!
        if code == "BARBELL_JUMP_SQUAT":
            if any(w in context_text for w in ("bilancier", "barbell")) and any(w in context_text for w in ("jump", "salt", "balz")):
                cat, code = "PLYO", "BARBELL_JUMP_SQUAT"
            elif any(w in context_text for w in ("jump", "salt", "balz")):
                cat, code = "PLYO", "JUMP_SQUAT"
            else:
                cat, code = "SQUAT", "BARBELL_BACK_SQUAT"

        # 2. JUMP_ROPE / corda quando nel testo NON c'è scritto "corda" o "rope"
        if "JUMP_ROPE" in code and not any(w in context_text for w in ("corda", "rope", "double under")):
            cat, code = "PLYO", "JUMP_SQUAT"

        # 3. SINGLE_LEG_ROMANIAN_DEADLIFT scelto al posto di ROMANIAN_DEADLIFT bilaterale
        if "SINGLE_LEG" in code and not any(w in context_text for w in ("singol", "una gamba", "1 gamba", "bulgar", "per gamba", "ciascuna gamba", "per lato", "unilateral", "single")):
            if "ROMANIAN" in code or "RDL" in code or "rumen" in context_text:
                cat, code = "DEADLIFT", "ROMANIAN_DEADLIFT"

        # 4. Plank zavorrato / con disco -> WEIGHTED_PLANK
        if code == "PLANK" and any(w in context_text for w in ("zavorr", "disco", "sovraccaric", "weighted", "con peso")):
            cat, code = "PLANK", "WEIGHTED_PLANK"

        # 5. V-Up / chiusure a V -> SIT_UP:V_UP (spesso confuso con CRUNCH generico)
        if any(w in context_text for w in ("v-up", "v up", "chiuditi a v", "chiusure a v", "chiusure a libro")):
            cat, code = "SIT_UP", "V_UP"

        # 6. Rotazioni ai cavi in ginocchio -> CHOP:KNEELING_ROTATIONAL_CHOP
        if "rotazion" in context_text and "cav" in context_text and "ginocchi" in context_text:
            cat, code = "CHOP", "KNEELING_ROTATIONAL_CHOP"

        # 7. Spingi giù con una gamba + elastico a spalliera -> BANDED_EXERCISES:HIP_EXTENSION
        #    mentre Estensioni gamba con elastico -> BANDED_EXERCISES:LEG_EXTENSION
        if "elastic" in context_text and ("estension" in context_text and "gamb" in context_text):
            cat, code = "BANDED_EXERCISES", "LEG_EXTENSION"
        elif "elastic" in context_text and ("spalliera" in context_text or "spingi giù" in context_text):
            cat, code = "BANDED_EXERCISES", "HIP_EXTENSION"

        # 8. Panca romana per gamba -> HYPEREXTENSION:SINGLE_LEG_BACK_EXTENSION
        if "panca romana" in context_text and ("per gamba" in context_text or "una gamba" in context_text):
            cat, code = "HYPEREXTENSION", "SINGLE_LEG_BACK_EXTENSION"

        # 9. Hollow Hold / Hollow Rock / Barchetta -> CRUNCH:HOLLOW_ROCK
        if any(w in context_text for w in ("hollow", "barchetta")):
            cat, code = "CRUNCH", "HOLLOW_ROCK"

        # 1. Match esatto (categoria, codice)
        if (cat, code) in by_cat_code:
            matched = by_cat_code[(cat, code)]
            item.category = matched["codice_categoria"]
            item.exercise_name = matched["codice_esercizio"]
            item.exercise_display_it = f"{matched['nome_italiano']} ({matched['nome_inglese']})" if matched["nome_italiano"].lower() != matched["nome_inglese"].lower() else matched["nome_italiano"]
            continue

        # 2. Match esatto per codice esercizio
        if code in by_code:
            matched = by_code[code]
            item.category = matched["codice_categoria"]
            item.exercise_name = matched["codice_esercizio"]
            item.exercise_display_it = f"{matched['nome_italiano']} ({matched['nome_inglese']})" if matched["nome_italiano"].lower() != matched["nome_inglese"].lower() else matched["nome_inglese"]
            continue

        # 3. Controllo nella mappa canonica italiana (cercando su disp + notes)
        canonical_matched = None
        for aliases, c_cat, c_code in CANONICAL_IT_ALIASES:
            if any(alias in context_text for alias in aliases):
                if (c_cat, c_code) in by_cat_code:
                    canonical_matched = by_cat_code[(c_cat, c_code)]
                    break
        if canonical_matched:
            item.category = canonical_matched["codice_categoria"]
            item.exercise_name = canonical_matched["codice_esercizio"]
            item.exercise_display_it = f"{canonical_matched['nome_italiano']} ({canonical_matched['nome_inglese']})"
            continue

        # 4. Ricerca intelligente multi-token (inglese + codice + italiano) con penalità per varianti non richieste
        code_words = set(re.findall(r"[a-z]{3,}", code.lower().replace("_", " ")))
        best_ex = None
        best_score = -999.0

        for e in all_ex:
            if "WHEELCHAIR" in e["codice_esercizio"]:
                continue
            cand_code_str = e["codice_esercizio"].lower().replace("_", " ")
            cand_en_str = e["nome_inglese"].lower()
            cand_it_str = e["nome_italiano"].lower()
            cand_code_words = set(re.findall(r"[a-z]{3,}", cand_code_str))

            token_overlap = len(code_words & cand_code_words) / max(1, len(code_words | cand_code_words)) if code_words else 0.0
            seq_code = difflib.SequenceMatcher(None, code.lower().replace("_", " "), cand_code_str).ratio() if code else 0.0
            seq_it = difflib.SequenceMatcher(None, disp.lower(), cand_it_str).ratio() if disp else 0.0
            seq_en = difflib.SequenceMatcher(None, disp.lower(), cand_en_str).ratio() if disp else 0.0

            score = max(token_overlap * 1.15, seq_code, seq_en, seq_it * 0.9)

            if "single_leg" in e["codice_esercizio"].lower() and "single" not in code.lower() and not any(w in context_text for w in ("singol", "una gamba", "bulgar", "per gamba", "ciascuna gamba")):
                score -= 0.35
            if "jump" in e["codice_esercizio"].lower() and "jump" not in code.lower() and not any(w in context_text for w in ("jump", "salt", "balz")):
                score -= 0.35

            if score > best_score:
                best_score = score
                best_ex = e

        if best_ex and best_score >= 0.40:
            item.category = best_ex["codice_categoria"]
            item.exercise_name = best_ex["codice_esercizio"]
            item.exercise_display_it = f"{best_ex['nome_italiano']} ({best_ex['nome_inglese']})"


SYSTEM_PROMPT_BASE = """Sei l'Assistente Personale Garmin per gli allenamenti di Francesco.
Il tuo compito è trasformare foto di schede d'allenamento o testi scritti da Francesco in un allenamento strutturato per Garmin Connect, rispettando SEMPRE queste REGOLE OBBLIGATORIE:

1. **SCHEDE CON PIÙ GIORNI / PIÙ ALLENAMENTI (`needs_workout_selection`)**:
   - Se la foto o il testo inviato contiene PIÙ allenamenti distinti (es. "Lunedì", "Martedì", "Giorno A", "Giorno B", "Settimana 1 / Settimana 2"), NON estrarli tutti insieme.
   - Imposta `status = "needs_workout_selection"`, elenca i titoli trovati in `detected_workout_titles` e chiedi in `assistant_message` quale singolo allenamento/giorno Francesco vuole estrarre per primo.
   - Se invece Francesco ha già specificato quale giorno vuole (o la foto/testo contiene un solo allenamento), procedi ad estrarre quell'unico allenamento.

2. **REGOLE FISSE DI MAPPATURA GARMIN**:
   - **SERIE, RIPETIZIONI E RECUPERI**: Per ogni esercizio (`item_type = "exercise_sets"`), compila SEMPRE `sets` (es. 4 per 4x6), `reps` (es. 6 per 4x5-6, prendendo il limite superiore del range) o `duration_seconds` (se a tempo, es. 45 per 45 sec), e `rest_seconds` (es. 180 per 3:00 min, 120 per 2:00 min, 90 per 1:30 min, 60 per 1:00 min).
   - **ZONA 2 -> ZONA 3 GARMIN**: Ogni volta che nella scheda o nel testo c'è scritto "Zona 2" o "Z2" (frequenza cardiaca), nel campo `hr_zone` DEVI impostare `3` (Zona 3 del Garmin) e indicare nella nota che corrisponde alla Zona 3 Garmin!
   - **TAPIS ROULANT / INDOOR -> CARDIO NO-GPS**: Se l'allenamento (o la corsa) si svolge su tapis roulant, tapis roulant curvo o indoor in palestra, `sport_type` DEVE essere `"cardio_training"` (così il Garmin non usa il GPS). Usa `"running"` solo per la corsa all'aperto e `"strength_training"` per le schede di forza/palestra/pesi/corpo libero.
   - **NOTE TECNICHE COMPLETE**: Nel campo `notes` di ogni singolo esercizio/step includi SEMPRE il nome originale dell'esercizio nella scheda + serie × ripetizioni (es. "Squat bilanciere 4x5-6 - Discesa controllata, risalita esplosiva") così Francesco legge il nome esatto della sua scheda sullo schermo dell'orologio anche quando la traduzione italiana di Garmin Connect ha un nome strano!
   - **PESI IN KG**: Se nella scheda è indicato un carico in kg (es. "con 15 kg", "manubri da 3 kg"), imposta `weight_kg` col valore numerico (es. `15.0`, `3.0`).

3. **TEMPO DI RECUPERO MANCANTE (`needs_missing_info`)**:
   - Non inventare MAI un tempo di recupero di default se nella scheda non è scritto!
   - Se in uno o più esercizi (`exercise_sets` o `repeat_intervals`) manca il tempo di recupero, compila comunque per intero l'oggetto `workout` impostando `rest_seconds = -1` per quegli esercizi, elenca i nomi degli esercizi senza recupero in `missing_rest_exercises` e imposta `status = "needs_missing_info"`.
   - Nel campo `assistant_message`, chiedi gentilmente a Francesco quanto recupero vuole impostare per quegli esercizi.
   - Se invece tutti i recuperi sono presenti (o l'utente te li ha appena comunicati), imposta `status = "ready_for_preview"`.

4. **SCELTA ACCURATA DEGLI ESERCIZI GARMIN (ATTENZIONE ALLE TRADUZIONI GARMIN!)**:
   - Nel database italiano di Garmin alcune traduzioni ufficiali sono fuorvianti: basati SEMPRE sul **CODICE INGLESE (`CODICE_ESERCIZIO`)** e sul **Nome Inglese** tra parentesi!
   - Regole d'oro per gli esercizi più comuni:
     * **Squat con bilanciere / Back Squat** -> usa `SQUAT` | `BARBELL_BACK_SQUAT` (NON usare mai `BARBELL_JUMP_SQUAT` a meno che non sia davvero uno squat con salto!).
     * **Front Squat con bilanciere** -> usa `SQUAT` | `BARBELL_FRONT_SQUAT`.
     * **Pressa / Pressa 45° / Leg Press** -> usa `SQUAT` | `LEG_PRESS`.
     * **Stacchi Rumeni / Stacco Rumeno / RDL (con bilanciere)** -> usa `DEADLIFT` | `ROMANIAN_DEADLIFT` (che in Garmin ha come traduzione italiana "Stacco da terra (bilanciere)", ma il codice ufficiale è `ROMANIAN_DEADLIFT`!). NON usare varianti `SINGLE_LEG_...` a meno che la scheda non dica esplicitamente "a una gamba / monolaterale".
     * **Stacchi Rumeni con manubri** -> usa `DEADLIFT` | `DUMBBELL_STRAIGHT_LEG_DEADLIFT`.
     * **Stacco da terra classico con bilanciere** -> usa `DEADLIFT` | `BARBELL_DEADLIFT`.
     * **Leg Curl (macchina femorali)** -> usa `LEG_CURL` | `LEG_CURL` (oppure `WEIGHTED_LEG_CURL`).
     * **Leg Extension (macchina quadricipiti)** -> usa `CRUNCH` | `LEG_EXTENSIONS`.
     * **Calf Raise / Polpacci in piedi** -> usa `CALF_RAISE` | `STANDING_CALF_RAISE` (o `STANDING_BARBELL_CALF_RAISE` se con bilanciere, `SEATED_CALF_RAISE` se seduto).
     * **Plank zavorrato / con disco** -> usa `PLANK` | `WEIGHTED_PLANK` (usa `PLANK` | `PLANK` se a corpo libero).
     * **Panca piana bilanciere** -> usa `BENCH_PRESS` | `BARBELL_BENCH_PRESS`.
     * **Panca inclinata manubri** -> usa `BENCH_PRESS` | `INCLINE_DUMBBELL_BENCH_PRESS`.
     * **Lat Machine** -> usa `PULL_UP` | `LAT_PULLDOWN`.
     * **Pulley basso** -> usa `ROW` | `SEATED_CABLE_ROW`.
     * **Rematore bilanciere** -> usa `ROW` | `BENT_OVER_ROW_WITH_BARBELL`.
     * **Military Press / Lento avanti** -> usa `SHOULDER_PRESS` | `MILITARY_PRESS`.
     * **Squat Bulgaro / Affondi Bulgari** -> usa `LUNGE` | `DUMBBELL_BULGARIAN_SPLIT_SQUAT` (o `BARBELL_BULGARIAN_SPLIT_SQUAT`).
     * **Hip Thrust** -> usa `HIP_RAISE` | `BARBELL_HIP_THRUST_WITH_BENCH`.
   - Catalogo codici ufficiali Garmin disponibili per questa scheda:

{subset_catalog}
"""


class GarminAIParser:
    """Parser AI multimodale basato su Gemini per estrarre e modificare gli allenamenti Garmin."""

    def __init__(self, api_key: Optional[str] = None):
        key = api_key or os.environ.get("GEMINI_API_KEY")
        if not key:
            raise ValueError(
                "Chiave GEMINI_API_KEY mancante! Aggiungila nel file .env del progetto."
            )
        self.client = genai.Client(
            api_key=key,
            http_options=types.HttpOptions(httpx_client=httpx.Client(timeout=20.0)),
        )

    def _extract_text_from_images(
        self,
        images_payload: list[dict],
    ) -> str:
        """
        Esegue un passaggio preliminare velocissimo (~2-3s) di lettura OCR delle immagini.
        Questo ci permette di conoscere i nomi esatti degli esercizi scritti nelle foto
        PRIMA di filtrare i 1548 esercizi Garmin e rende la generazione JSON successiva
        istantanea (~3s) e accuratissima!
        """
        ocr_input = list(images_payload) + [
            {
                "type": "text",
                "text": (
                    "Trascrivi fedelmente tutto il testo della scheda di allenamento visibile "
                    "in queste immagini (titolo, esercizi, serie, ripetizioni, recuperi, pesi e note tecniche). "
                    "Se sono più screenshot che scorrono la stessa scheda, uniscili in ordine senza duplicare le righe ripetute."
                ),
            }
        ]
        for model_name in (PRIMARY_MODEL, FALLBACK_MODEL):
            try:
                res = self.client.interactions.create(
                    model=model_name,
                    input=ocr_input,
                    generation_config={"thinking_level": "low"},
                    store=False,
                )
                if res.output_text:
                    return res.output_text.strip()
            except Exception:
                continue
        return ""

    def analyze_input(
        self,
        user_text: Optional[str] = None,
        image_path: Optional[str | Path] = None,
        image_bytes: Optional[bytes] = None,
        images_list: Optional[list[bytes]] = None,
        image_mime_type: str = "image/jpeg",
        current_workout: Optional[WorkoutProposal] = None,
        conversation_context: Optional[str] = None,
    ) -> AIAnalysisResult:
        """
        Analizza un input (testo e/o una o più immagini) oppure applica una modifica/risposta
        al `current_workout` in corso di revisione.
        """
        images_payload: list[dict] = []

        if image_path is not None:
            p = Path(image_path)
            raw = p.read_bytes()
            mime, _ = mimetypes.guess_type(str(p))
            b64 = base64.b64encode(raw).decode("utf-8")
            images_payload.append({
                "type": "image",
                "data": b64,
                "mime_type": mime or "image/jpeg",
            })
        elif images_list:
            for img_b in images_list:
                b64 = base64.b64encode(img_b).decode("utf-8")
                images_payload.append({
                    "type": "image",
                    "data": b64,
                    "mime_type": image_mime_type,
                })
        elif image_bytes is not None:
            b64 = base64.b64encode(image_bytes).decode("utf-8")
            images_payload.append({
                "type": "image",
                "data": b64,
                "mime_type": image_mime_type,
            })

        # Se ci sono immagini e non abbiamo ancora il testo trascritto, facciamo OCR veloce (~3s)
        ocr_text = ""
        if images_payload and not conversation_context:
            ocr_text = self._extract_text_from_images(images_payload)

        prompt_parts: list[str] = []
        if conversation_context:
            prompt_parts.append(f"TESTO / CONTESTO DELLA SCHEDA PRECEDENTE:\n{conversation_context}\n")
        if ocr_text:
            prompt_parts.append(f"TESTO TRASCRITTO DALLE IMMAGINI DELLA SCHEDA:\n{ocr_text}\n")

        if current_workout is not None:
            workout_json = current_workout.model_dump_json(indent=2)
            prompt_parts.append(
                f"BOZZA ATTUALE DELL'ALLENAMENTO (JSON):\n{workout_json}\n\n"
                "L'utente ha inviato il messaggio qui sotto per rispondere a una domanda "
                "(es. indicare i tempi di recupero mancanti o scegliere il giorno) oppure per chiedere modifiche "
                "alla bozza attuale. Aggiorna l'allenamento di conseguenza e, se ora tutti i dati (inclusi i recuperi) "
                "sono completi, imposta status='ready_for_preview'."
            )

        if user_text:
            prompt_parts.append(f"MESSAGGIO DELL'UTENTE:\n{user_text}")
        elif not prompt_parts:
            prompt_parts.append(
                "Estrai la scheda di allenamento seguendo tutte le regole."
            )

        combined_query = f"{user_text or ''} {conversation_context or ''} {ocr_text}"
        if current_workout:
            combined_query += " " + " ".join(
                f"{i.exercise_name} {i.exercise_display_it} {i.notes}" for i in current_workout.items
            )
        subset_catalog = build_relevant_exercises_subset(combined_query)
        sys_instruction = SYSTEM_PROMPT_BASE.format(subset_catalog=subset_catalog)

        # Se abbiamo già trascritto il testo via OCR con successo, passiamo solo il testo strutturato
        # alla chiamata con JSON schema: è 10 volte più veloce (~3s) e non va mai in timeout 503!
        contents: list[dict] = []
        if images_payload and not ocr_text:
            contents.extend(images_payload)
        contents.append({
            "type": "text",
            "text": "\n\n".join(prompt_parts),
        })

        last_err = None
        for model_name in (PRIMARY_MODEL, FALLBACK_MODEL):
            try:
                interaction = self.client.interactions.create(
                    model=model_name,
                    system_instruction=sys_instruction,
                    input=contents,
                    generation_config={"thinking_level": "low"},
                    response_format={
                        "type": "text",
                        "mime_type": "application/json",
                        "schema": AIAnalysisResult.model_json_schema(),
                    },
                    store=False,
                )
                result = AIAnalysisResult.model_validate_json(interaction.output_text)
                if ocr_text:
                    result.extracted_ocr_text = ocr_text
                validate_and_snap_garmin_exercises(result.workout)
                return result
            except Exception as e:
                last_err = e
                continue

        raise RuntimeError(f"Errore chiamata Gemini: {last_err}") from last_err

