"""
Modulo AI (Gemini 3.8 Flash / 3.5 Flash-Lite via google-genai SDK) per analizzare foto e testi di allenamento,
mappare gli esercizi sui 1548 codici ufficiali Garmin Connect tramite ricerca intelligente e validazione locale,
gestire schede multi-giorno, chiedere eventuali tempi di recupero mancanti e applicare modifiche conversazionali.
"""
from __future__ import annotations

import base64
import difflib
import logging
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

logger = logging.getLogger(__name__)

PRIMARY_MODEL = "gemini-3.5-flash-lite"
FALLBACK_MODEL = "gemini-3.1-flash-lite"
MODEL_CHAIN = (PRIMARY_MODEL, "gemini-3.8-flash", FALLBACK_MODEL)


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
    # Polpacci e Mobilità / Anca
    (("calf raise seduto", "polpacci seduto", "seated calf raise", "calf machine seduto"), "CALF_RAISE", "SEATED_CALF_RAISE"),
    (("calf raise", "polpacci in piedi", "standing calf raise", "polpacci", "sollevamento polpacci"), "CALF_RAISE", "STANDING_CALF_RAISE"),
    (("abduzione anca", "abduzioni anca", "abductor machine", "abduzione bacino", "standing hip abduction"), "HIP_STABILITY", "STANDING_HIP_ABDUCTION"),
    (("adduzione anca", "adduzioni anca", "adductor machine", "adduzione bacino", "standing adduction"), "HIP_STABILITY", "STANDING_ADDUCTION"),
    # Petto
    (("chest press presa neutra 45", "chest press 45", "chest press inclinata presa neutra", "spinte su panca inclinata presa neutra"), "BENCH_PRESS", "NEUTRAL_GRIP_DUMBBELL_INCLINE_BENCH_PRESS"),
    (("chest press presa neutra", "chest press guidata", "chest press", "spinte presa neutra su panca"), "BENCH_PRESS", "NEUTRAL_GRIP_DUMBBELL_BENCH_PRESS"),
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
    (("t-bar row", "t bar row", "rematore con petto supportato", "rematore t-bar", "remata con barra a t"), "ROW", "T_BAR_ROW"),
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
    (("dead bug", "deadbug", "brace supino", "heel slide", "scivolamento tallone"), "HIP_STABILITY", "DEAD_BUG"),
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


def build_relevant_exercises_subset(query_text: str, max_items: int = 100) -> str:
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
        for exotic in ("swiss_ball", "bosu", "sliding", "towel", "sled", "tire", "ruck", "battle_rope", "sandbag", "suspension"):
            if (exotic in code.lower() or exotic in cat.lower()) and exotic.replace("_", " ") not in (query_text or "").lower():
                score -= 10.0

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


def _snap_single_exercise(
    cat: str,
    code: str,
    disp: str,
    notes: str,
    by_cat_code: dict,
    by_code: dict,
    all_ex: list,
) -> tuple[str, str, str]:
    """Valida e aggancia un singolo esercizio al catalogo Garmin applicando le regole anti-allucinazione."""
    cat = (cat or "").strip().upper()
    code = (code or "").strip().upper()
    disp = (disp or "").strip()
    notes = (notes or "").strip()
    # ATTENZIONE: usiamo solo disp + notes (senza `code`) per verificare cosa c'è davvero scritto nella scheda!
    context_text = f"{disp} {notes}".lower().strip()
    if not context_text:
        context_text = code.lower().replace("_", " ")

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

    # 7. Spingi giù con una gamba + elastico a spalliera / Leg Extension -> CRUNCH:LEG_EXTENSIONS
    if "elastic" in context_text and ("estension" in context_text and "gamb" in context_text):
        cat, code = "BANDED_EXERCISES", "LEG_EXTENSION"
    elif "elastic" in context_text and ("spalliera" in context_text or "spingi giù" in context_text):
        cat, code = "BANDED_EXERCISES", "HIP_EXTENSION"
    elif any(w in context_text for w in ("leg extension", "estensione gambe", "estensioni delle gambe", "estensione quadricipiti")):
        cat, code = "CRUNCH", "LEG_EXTENSIONS"

    # 8. Chest Press (senza Swiss Ball / TRX / Sled) -> BENCH_PRESS:NEUTRAL_GRIP_DUMBBELL_BENCH_PRESS (o INCLINE se 45°/inclinata)
    if ("chest press" in context_text or code == "CHEST_PRESS" or "SWISS_BALL" in code) and not any(
        w in context_text for w in ("swiss ball", "palla svizzera", "fitball", "trx", "sospension", "sled", "slitta", "cavo", "cable")
    ):
        if "chest press" in context_text or code in ("CHEST_PRESS", "SWISS_BALL_DUMBBELL_CHEST_PRESS", "ALTERNATING_DUMBBELL_CHEST_PRESS_ON_SWISS_BALL"):
            if any(w in context_text for w in ("45°", "45 gradi", "inclinat", "incline")):
                cat, code = "BENCH_PRESS", "NEUTRAL_GRIP_DUMBBELL_INCLINE_BENCH_PRESS"
            else:
                cat, code = "BENCH_PRESS", "NEUTRAL_GRIP_DUMBBELL_BENCH_PRESS"

    # 9. Panca romana per gamba -> HYPEREXTENSION:SINGLE_LEG_BACK_EXTENSION
    if "panca romana" in context_text and ("per gamba" in context_text or "una gamba" in context_text):
        cat, code = "HYPEREXTENSION", "SINGLE_LEG_BACK_EXTENSION"

    # 10. Hollow Hold / Hollow Rock / Barchetta -> CRUNCH:HOLLOW_ROCK
    if any(w in context_text for w in ("hollow", "barchetta")):
        cat, code = "CRUNCH", "HOLLOW_ROCK"

    # 11. Hanging Leg Raise / Addome sbarra -> LEG_RAISE:HANGING_LEG_RAISE
    if any(w in context_text for w in ("hanging leg", "appeso alla sbarra", "gambe alla sbarra", "leg raise")):
        cat, code = "LEG_RAISE", "HANGING_LEG_RAISE"

    # 12. Mountain Climber / Mountain Climber Incrociato -> PLANK:CROSS_BODY_MOUNTAIN_CLIMBER
    if "mountain climber" in context_text:
        if any(w in context_text for w in ("incrociat", "cross", "opposto")):
            cat, code = "PLANK", "CROSS_BODY_MOUNTAIN_CLIMBER"
        else:
            cat, code = "PLANK", "MOUNTAIN_CLIMBER"

    # 13. Evitiamo che codici omonimi cadano in SUSPENSION, BANDED_EXERCISES, SANDBAG o SLED se non richiesti nel testo
    if cat in ("SUSPENSION", "SANDBAG", "SLED", "BATTLE_ROPE") and not any(
        w in context_text for w in ("trx", "sospension", "anelli", "sandbag", "sacca", "sled", "slitta", "rope", "fune")
    ):
        cat = ""

    # 1. Match esatto (categoria, codice)
    if (cat, code) in by_cat_code:
        matched = by_cat_code[(cat, code)]
        disp_out = f"{matched['nome_italiano']} ({matched['nome_inglese']})" if matched["nome_italiano"].lower() != matched["nome_inglese"].lower() else matched["nome_italiano"]
        return matched["codice_categoria"], matched["codice_esercizio"], disp_out

    # 2. Match esatto per codice esercizio (preferendo sempre la categoria standard rispetto a SUSPENSION/SANDBAG/SLED)
    if code in by_code:
        matched = by_code[code]
        disp_out = f"{matched['nome_italiano']} ({matched['nome_inglese']})" if matched["nome_italiano"].lower() != matched["nome_inglese"].lower() else matched["nome_inglese"]
        return matched["codice_categoria"], matched["codice_esercizio"], disp_out

    # 3. Controllo nella mappa canonica italiana
    for aliases, c_cat, c_code in CANONICAL_IT_ALIASES:
        if any(alias in context_text for alias in aliases):
            if (c_cat, c_code) in by_cat_code:
                matched = by_cat_code[(c_cat, c_code)]
                return matched["codice_categoria"], matched["codice_esercizio"], f"{matched['nome_italiano']} ({matched['nome_inglese']})"

    # 4. Ricerca intelligente multi-token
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
        if e["codice_categoria"] in ("SUSPENSION", "SANDBAG", "SLED", "BANDED_EXERCISES") and not any(w in context_text for w in ("trx", "sospension", "sandbag", "sled", "elastic", "band")):
            score -= 0.35
        if "swiss_ball" in e["codice_esercizio"].lower() and not any(w in context_text for w in ("swiss", "palla", "fitball")):
            score -= 0.35

        if score > best_score:
            best_score = score
            best_ex = e

    if best_ex and best_score >= 0.40:
        return best_ex["codice_categoria"], best_ex["codice_esercizio"], f"{best_ex['nome_italiano']} ({best_ex['nome_inglese']})"

    return cat, code, disp or code


def validate_and_snap_garmin_exercises(proposal: Optional[WorkoutProposal]) -> list[str]:
    """Verifica e corregge tutti gli esercizi e normalizza eventuali tempi di recupero mancanti con default smart."""
    defaulted_rests: list[str] = []
    if not proposal:
        return defaulted_rests
    all_ex = load_garmin_exercises()
    valid_categories = (
        {e["codice_categoria"].strip().upper() for e in all_ex if e.get("codice_categoria")}
        if all_ex
        else set()
    )
    by_cat_code = {(e["codice_categoria"], e["codice_esercizio"]): e for e in all_ex} if all_ex else {}
    # Costruiamo by_code dando priorità alle categorie standard (evitando che codici omonimi come SQUAT, ROW, PUSH_UP, CURL, PLANK
    # vengano sovrascritti da SUSPENSION, BANDED_EXERCISES, SANDBAG o SLED).
    exotic_cats = {"SUSPENSION", "BANDED_EXERCISES", "SANDBAG", "SLED", "BATTLE_ROPE"}
    by_code: dict[str, dict] = {}
    if all_ex:
        for e in all_ex:
            c_code = e["codice_esercizio"]
            if c_code not in by_code or by_code[c_code]["codice_categoria"] in exotic_cats:
                by_code[c_code] = e

    for item in proposal.items:
        if item.item_type in ("warmup", "cooldown", "recovery", "interval", "repeat_intervals"):
            if proposal.sport_type in ("running", "cycling"):
                item.category = ""
                item.exercise_name = ""
            elif item.item_type != "repeat_intervals" and (item.category or item.exercise_name):
                cat = (item.category or "").strip().upper()
                if valid_categories and cat not in valid_categories:
                    c, co, d = _snap_single_exercise(
                        item.category,
                        item.exercise_name,
                        item.exercise_display_it,
                        item.notes,
                        by_cat_code,
                        by_code,
                        all_ex,
                    )
                    if c in valid_categories:
                        item.category, item.exercise_name, item.exercise_display_it = c, co, d
                    else:
                        item.category = ""
                        item.exercise_name = ""
            if item.item_type == "repeat_intervals" and (item.rest_seconds is None or item.rest_seconds < 0):
                item.rest_seconds = 60
                defaulted_rests.append("Ripetute")
        elif item.item_type == "exercise_sets":
            if all_ex:
                c, co, d = _snap_single_exercise(item.category, item.exercise_name, item.exercise_display_it, item.notes, by_cat_code, by_code, all_ex)
                if valid_categories and c not in valid_categories:
                    c, co = "CORE", ""
                item.category, item.exercise_name, item.exercise_display_it = c, co, d
            if item.rest_seconds is None or item.rest_seconds < 0:
                item.rest_seconds = 60
                defaulted_rests.append(item.exercise_display_it or item.exercise_name or "Esercizio")
        elif item.item_type == "circuit":
            for st in item.circuit_stations:
                if all_ex:
                    c, co, d = _snap_single_exercise(st.category, st.exercise_name, st.exercise_display_it, st.notes, by_cat_code, by_code, all_ex)
                    if valid_categories and c not in valid_categories:
                        c, co = "CORE", ""
                    st.category, st.exercise_name, st.exercise_display_it = c, co, d
                if st.rest_seconds is None or st.rest_seconds < 0:
                    st.rest_seconds = 0
            if item.circuit_rest_between_rounds is None or item.circuit_rest_between_rounds <= 0:
                item.circuit_rest_between_rounds = 60
                defaulted_rests.append(item.notes or "Circuito (fine giro)")

    return defaulted_rests


SYSTEM_PROMPT_BASE = """Sei l'Assistente Personale Garmin per gli allenamenti di Francesco.
Il tuo compito è trasformare foto di schede d'allenamento o testi scritti da Francesco in un allenamento strutturato per Garmin Connect, rispettando SEMPRE queste REGOLE OBBLIGATORIE:

1. **SCHEDE CON PIÙ GIORNI / PIÙ ALLENAMENTI (`needs_workout_selection`)**:
   - Se non è attiva la modalità "Allenamento Unico" e l'input contiene PIÙ allenamenti di giorni distinti (es. "Lunedì", "Martedì", "Giorno A", "Giorno B"), imposta `status = "needs_workout_selection"`, elenca tutti i titoli trovati in `detected_workout_titles` e trascrivi l'intero testo di tutti i giorni in `extracted_ocr_text`.
   - Se invece Francesco ha scelto "Allenamento Unico" o ha specificato quale giorno vuole, imposta SEMPRE `status = "ready_for_preview"` ed estrai tutti gli esercizi e i circuiti in `workout.items`.

2. **CIRCUITI, SUPERSET E TABATA (`item_type = "circuit"`)**:
   - Quando nella scheda trovi un blocco di esercizi eseguiti in sequenza a stazioni con più giri (es. *"Circuito Addominali 3 giri"*, *"Superset 4 serie di Es 1 + Es 2"* o *"Tabata"*), DEVI usare `item_type = "circuit"`.
   - Imposta:
     * `circuit_rounds`: il numero totale di giri/serie del circuito (es. 3 per "3 giri"; se non specificato ma gli esercizi indicano 3 serie, usa 3).
     * `circuit_rest_between_rounds`: il tempo di recupero in secondi al termine di ogni giro (es. 120 per 2 min; se non specificato nella scheda, imposta `60` come default).
     * `circuit_stations`: la lista ordinata di ciascun esercizio/stazione del giro. Per ogni stazione compila `category`, `exercise_name`, `exercise_display_it`, `reps` (es. 10 per 8-12 rip) o `duration_seconds` (es. 45 per 45s), `rest_seconds` (`0` se senza pausa tra le stazioni o non specificato, altrimenti i secondi indicati) e `notes`.
   - Esempio reale "Circuito Addominali Pesanti 3 giri (Hanging leg raise 10 rip, V-ups 15 rip, Hollow hold 45s, Mountain climber incrociato 40s, rec 2 min tra i giri)":
     -> `item_type`: "circuit"
     -> `circuit_rounds`: 3
     -> `circuit_rest_between_rounds`: 120
     -> `circuit_stations`:
        1. Hanging Leg Raise (`LEG_RAISE:HANGING_LEG_RAISE`), reps: 10, rest_seconds: 0
        2. V-Ups (`SIT_UP:V_UP`), reps: 15, rest_seconds: 0
        3. Hollow Hold (`CRUNCH:HOLLOW_ROCK`), duration_seconds: 45, rest_seconds: 0
        4. Mountain Climber Incrociato (`PLANK:CROSS_BODY_MOUNTAIN_CLIMBER`), duration_seconds: 40, rest_seconds: 0

3. **REGOLE FISSE DI MAPPATURA GARMIN**:
   - **SERIE, RIPETIZIONI E RECUPERI**: Per ogni esercizio classico (`item_type = "exercise_sets"`), compila SEMPRE `sets` (es. 4 per 4x6), `reps` (es. 10 per 3x8-10, scegliendo il valore target/massimo) o `duration_seconds` (se a tempo, es. 45 per 45s), e `rest_seconds` (es. 180 per 3:00 min, 120 per 2:00 min, 90 per 1:30 min, 60 per 1:00 min).
   - **ZONE CARDIO GARMIN (MAPPATURA DIRETTA 1:1)**: Ogni volta che nella scheda o nel testo è indicata una zona cardio (es. "Zona 2", "Z2", "Zona 3", "Z4"), nel campo `hr_zone` DEVI impostare esattamente quel numero di zona Garmin (es. "Zona 2" / "Z2" -> `hr_zone = 2`, "Zona 3" -> `hr_zone = 3`). Non spostare la Zona 2 su Zona 3!
   - **INTERVALLO DI PASSO STRETTO PER BLOCCHI LUNGHI / RIPETUTE DI CORSA (PROFILO VELOCISTA vs FONDO 10K)**:
     * Per qualsiasi allenamento di corsa (`sport_type == "running"`) con **ripetute o blocchi lunghi >= 150 m o >= 1 min** in stile velocista / Team Volpe (*extensive tempo*, resistenza aerobica a blocchi), imposta SEMPRE un target passo stretto di **`10 s/km`** (`pace_min_per_km_fast` e `pace_min_per_km_slow`, lasciando `hr_zone = 0`), evitando partenze troppo forti:
       - `150 m`: `2:55–3:05/km` (carico) · `3:10–3:20/km` (scarico)
       - `200 m`: `3:00–3:10/km` (carico) · `3:15–3:25/km` (scarico)
       - `400–600 m`: `3:35–3:45/km` (carico) · `3:50–4:00/km` (scarico)
     * Escludi dal target passo GPS gli sprint brevi (`<= 80 m`) e le salite brevi (`<= 50 m`).
     * Per le corse lunghe continue di fondo / piano 10K in Zona 2, mantieni invece il target a **Zona FC (`hr_zone = 2`)** salvo lavori specifici di ritmo già definiti.
   - **TAPIS ROULANT / INDOOR / CICLISMO -> SPORT TYPE CORRETTO**:
     * Per **bici, cyclette, rulli, spinning, ciclismo indoor o outdoor**, `sport_type` DEVE essere `"cycling"` (lasciando `category = ""` e `exercise_name = ""` sugli step `warmup`, `interval`, `cooldown`, `recovery`).
     * Per **tapis roulant, tapis curvo o cardio indoor generico**, `sport_type` DEVE essere `"cardio_training"` (così il Garmin non usa il GPS).
     * Usa `"running"` solo per la corsa all'aperto e `"strength_training"` per le schede di forza/palestra/pesi/corpo libero.
   - **NOTE TECNICHE COMPLETE**: Nel campo `notes` di ogni singolo esercizio o stazione includi SEMPRE il nome originale dell'esercizio + serie × ripetizioni + consigli tecnici, così Francesco legge il nome esatto sullo schermo dell'orologio.
   - **PESI IN KG**: Se nella scheda è indicato un carico in kg (es. "con 15 kg", "manubri da 3 kg"), imposta `weight_kg` col valore numerico.

4. **RECUPERI MANCANTI -> USA DEFAULT INTELLIGENTI E MOSTRA SUBITO L'ANTEPRIMA (`ready_for_preview`)**:
   - NON bloccare MAI l'anteprima con `needs_missing_info` e NON mettere mai `-1` nei recuperi!
   - Se per una stazione di un circuito non è scritto il recupero, imposta `rest_seconds = 0` (passaggio immediato alla stazione successiva).
   - Se a fine giro di un circuito non è scritto il recupero, imposta `circuit_rest_between_rounds = 60` (1:00 min).
   - Se per un esercizio classico in serie (`exercise_sets`) non è scritto il recupero, imposta `rest_seconds = 60` (o `90` per esercizi multiarticolari pesanti) e segnala in `assistant_message` quale recupero di default hai applicato così Francesco può caricarlo subito o scriverti se vuole cambiarlo.
   - Imposta SEMPRE `status = "ready_for_preview"`.

5. **SCELTA ACCURATA DEGLI ESERCIZI GARMIN (ATTENZIONE ALLE TRADUZIONI GARMIN!)**:
   - Basati SEMPRE sul **CODICE INGLESE (`CODICE_ESERCIZIO`)** e sul **Nome Inglese** tra parentesi!
   - Regole d'oro per gli esercizi più comuni:
     * **Squat con bilanciere / Back Squat** -> usa `SQUAT` | `BARBELL_BACK_SQUAT`.
     * **Front Squat con bilanciere** -> usa `SQUAT` | `BARBELL_FRONT_SQUAT`.
     * **Pressa / Pressa 45° / Leg Press** -> usa `SQUAT` | `LEG_PRESS`.
     * **Stacchi Rumeni / RDL (con bilanciere)** -> usa `DEADLIFT` | `ROMANIAN_DEADLIFT`. NON usare varianti `SINGLE_LEG_...` se bilaterale.
     * **Stacchi Rumeni con manubri** -> usa `DEADLIFT` | `DUMBBELL_STRAIGHT_LEG_DEADLIFT`.
     * **Stacco da terra classico con bilanciere** -> usa `DEADLIFT` | `BARBELL_DEADLIFT`.
     * **Leg Curl (macchina femorali)** -> usa `LEG_CURL` | `LEG_CURL` (oppure `WEIGHTED_LEG_CURL`).
     * **Leg Extension (macchina quadricipiti)** -> usa `CRUNCH` | `LEG_EXTENSIONS`.
     * **Calf Raise / Polpacci in piedi o alla pressa** -> usa `CALF_RAISE` | `STANDING_CALF_RAISE`.
     * **Plank zavorrato / con disco** -> usa `PLANK` | `WEIGHTED_PLANK` (usa `PLANK` | `PLANK` se a corpo libero).
     * **Panca piana bilanciere** -> usa `BENCH_PRESS` | `BARBELL_BENCH_PRESS`.
     * **Panca inclinata manubri** -> usa `BENCH_PRESS` | `INCLINE_DUMBBELL_BENCH_PRESS`.
     * **Lat Machine** -> usa `PULL_UP` | `LAT_PULLDOWN`.
     * **Pulley basso** -> usa `ROW` | `SEATED_CABLE_ROW`.
     * **Rematore bilanciere** -> usa `ROW` | `BENT_OVER_ROW_WITH_BARBELL`.
     * **Military Press / Lento avanti** -> usa `SHOULDER_PRESS` | `MILITARY_PRESS`.
     * **Squat Bulgaro / Affondi Bulgari** -> usa `LUNGE` | `DUMBBELL_BULGARIAN_SPLIT_SQUAT`.
     * **Hip Thrust** -> usa `HIP_RAISE` | `BARBELL_HIP_THRUST_WITH_BENCH`.
     * **Hanging Leg Raise / Gambe tese alla sbarra** -> usa `LEG_RAISE` | `HANGING_LEG_RAISE`.
     * **V-Up / Chiusure a libretto** -> usa `SIT_UP` | `V_UP`.
     * **Hollow Hold / Hollow Rock / Barchetta** -> usa `CRUNCH` | `HOLLOW_ROCK`.
     * **Mountain Climber (incrociato)** -> usa `PLANK` | `CROSS_BODY_MOUNTAIN_CLIMBER`.
   - Catalogo codici ufficiali Garmin disponibili per questa scheda:

{subset_catalog}

6. **COMPLETEZZA ASSOLUTA DI TUTTI GLI ESERCIZI (`items`)**:
   - L'array `items` di `workout` DEVE contenere TUTTI gli esercizi e blocchi della scheda, dal primo all'ultimo, nell'ordine in cui compaiono nelle foto o nel testo, evitando duplicati se due screenshot si sovrappongono.
   - NON fermarti mai a un solo esercizio o a un esempio parziale!
   - Per ogni esercizio compila fedelmente: `sets`, `reps` o `duration_seconds`, `weight_kg` (se presente), `rest_seconds` e una ricca nota descrittiva in `notes`.

7. **RISCALDAMENTO E MOBILITÀ (REGOLA TASTO LAP)**:
   - **Palestra (Cyclette vs Mobilità)**: Se nel riscaldamento è presente una fase cardio su Cyclette, Tapis roulant o Ergometro aerobico, mantieni la durata a tempo (es. 5 min / 300s). Per TUTTI gli altri blocchi di riscaldamento a corpo libero, stretching o mobilità articolare (es. 'Mobilità Generale', 'Mobilità Specifica', 'Mobilità dinamica'), imposta SEMPRE `use_lap_button = True` e `duration_seconds = 0`, indicando nelle note di premere il tasto LAP quando hai finito per avanzare.
   - **Corsa all'aperto / Ripetute**: Subito dopo il riscaldamento aerobico continuo di corsa blanda (es. 8-10 min a tempo), inserisci SEMPRE uno step di transizione per 'Tecnica di corsa e attivazione' (andature, skip, mobilità dinamica per anche e caviglie) impostato con `use_lap_button = True` e `duration_seconds = 0`, così l'utente può prepararsi e premere il tasto LAP solo quando è pronto sulla linea di partenza per la prima ripetuta.
"""


def _get_enhanced_analysis_schema() -> dict:
    """Arricchisce lo schema JSON per forzare Gemini ad estrarre tutti gli esercizi e le stazioni dei circuiti."""
    schema = AIAnalysisResult.model_json_schema()

    def enhance(d):
        if isinstance(d, dict):
            if "properties" in d:
                props = d["properties"]
                if "circuit_stations" in props:
                    props["circuit_stations"]["description"] = (
                        "OBBLIGATORIO per item_type=='circuit': elenco ordinato di tutte le stazioni/esercizi del circuito. "
                        "NON lasciare mai vuoto! Inserisci ogni singolo esercizio con category, exercise_name, reps o duration_seconds, rest_seconds e notes."
                    )
                if "items" in props:
                    props["items"]["description"] = (
                        "CRUCIALE: Array con TUTTI gli esercizi e circuiti della scheda, uno per ogni esercizio/circuito distinto. "
                        "Non omettere mai nessun esercizio!"
                    )
                if "sets" in props and "reps" in props and "rest_seconds" in props:
                    d["required"] = list(set(d.get("required", []) + ["item_type", "sets", "reps", "duration_seconds", "rest_seconds", "notes"]))
                if "circuit_rounds" in props and "circuit_stations" in props:
                    d["required"] = list(set(d.get("required", []) + ["circuit_rounds", "circuit_rest_between_rounds", "circuit_stations"]))
            for v in d.values():
                enhance(v)
        elif isinstance(d, list):
            for v in d:
                enhance(v)

    enhance(schema)
    return schema


class GarminAIParser:
    """Parser AI multimodale ultra-rapido basato su Gemini 3 Flash per estrarre e modificare gli allenamenti Garmin."""

    def __init__(self, api_key: Optional[str] = None):
        key = api_key or os.environ.get("GEMINI_API_KEY")
        if not key:
            raise ValueError(
                "Chiave GEMINI_API_KEY mancante! Aggiungila nel file .env del progetto."
            )
        self.client = genai.Client(
            api_key=key,
            http_options=types.HttpOptions(
                httpx_client=httpx.Client(timeout=22.0),
                retry_options=types.HttpRetryOptions(attempts=2),
            ),
        )

    def analyze_input(
        self,
        user_text: Optional[str] = None,
        image_path: Optional[str | Path] = None,
        image_bytes: Optional[bytes] = None,
        images_list: Optional[list[bytes]] = None,
        image_mime_type: str = "image/jpeg",
        current_workout: Optional[WorkoutProposal] = None,
        conversation_context: Optional[str] = None,
        force_single_workout: bool = False,
    ) -> AIAnalysisResult:
        """
        Analizza un input (testo e/o una o più immagini) in un'UNICA chiamata multimodale veloce (~3-5s)
        oppure applica una modifica conversazionale al `current_workout` in corso di revisione.
        """
        contents_parts: list[types.Part | str] = []

        if image_path is not None:
            p = Path(image_path)
            raw = p.read_bytes()
            mime, _ = mimetypes.guess_type(str(p))
            contents_parts.append(types.Part.from_bytes(data=raw, mime_type=mime or "image/jpeg"))
        elif images_list:
            for img_b in images_list:
                contents_parts.append(types.Part.from_bytes(data=img_b, mime_type=image_mime_type))
        elif image_bytes is not None:
            contents_parts.append(types.Part.from_bytes(data=image_bytes, mime_type=image_mime_type))

        prompt_parts: list[str] = []
        if conversation_context and not force_single_workout:
            prompt_parts.append(f"TESTO / CONTESTO DELLA SCHEDA:\n{conversation_context}\n")

        if force_single_workout:
            prompt_parts.append(
                "⚠️ DIRETTIVA OBBLIGATORIA — ALLENAMENTO UNICO:\n"
                "Francesco ha confermato esplicitamente che TUTTE le immagini allegate appartengono a UN UNICO ALLENAMENTO COMPLETO.\n"
                "- È ASSOLUTAMENTE VIETATO impostare status='needs_workout_selection'!\n"
                "- Imposta SEMPRE status='ready_for_preview'.\n"
                "- Leggi tutte le immagini allegate dall'inizio alla fine, unisci gli screenshot che scorrono la scheda eliminando eventuali righe ripetute tra uno screenshot e il successivo, ed estrai TUTTI gli esercizi e i circuiti (inclusi eventuali circuiti addominali finali) in un unico array `workout.items` completo e ordinato!"
            )

        if current_workout is not None:
            workout_json = current_workout.model_dump_json(indent=2)
            prompt_parts.append(
                f"BOZZA ATTUALE DELL'ALLENAMENTO (JSON):\n{workout_json}"
            )
            if user_text:
                prompt_parts.append(
                    f"MESSAGGIO DELL'UTENTE CON LE MODIFICHE RICHIESTE:\n\"{user_text}\"\n\n"
                    "COMPITO: Modifica la BOZZA ATTUALE DELL'ALLENAMENTO (JSON) applicando con precisione le istruzioni dell'utente:\n"
                    "- Se chiede di cambiare tempi di recupero (es. 'metti 90s', 'aumenta la pausa'), serie, ripetizioni o carichi in kg, modificali nei relativi esercizi.\n"
                    "- Se chiede di sostituire o cambiare un esercizio (es. 'al posto di X metti Y'), sostituiscilo mappandolo sul codice Garmin ufficiale corrispondente.\n"
                    "- Se chiede di rimuovere o eliminare un esercizio (es. 'togli il secondo esercizio', 'cancella gli affondi'), rimuovilo dall'array items.\n"
                    "- Se chiede di aggiungere un esercizio, aggiungilo nella posizione corretta.\n"
                    "- Se chiede di cambiare il nome dell'allenamento o le note tecniche, aggiornali.\n"
                    "- Se chiede modifiche a un circuito (stazioni, numero di giri o recupero tra i giri), aggiorna il blocco circuito.\n"
                    "- IMPORTANTE: Mantieni invariati tutti gli altri esercizi, serie e dettagli che l'utente non ha chiesto di modificare!\n"
                    "Imposta status='ready_for_preview' e spiega in assistant_message cosa hai modificato."
                )
            else:
                prompt_parts.append(
                    "Conferma o aggiorna la bozza attuale dell'allenamento impostando status='ready_for_preview'."
                )
        elif user_text:
            prompt_parts.append(
                f"ISTRUZIONI / TESTO DELL'UTENTE:\n{user_text}\n\n"
                "COMPITO: Estrai TUTTI gli esercizi e circuiti presenti nella scheda in ordine cronologico. "
                "Ciascun esercizio o circuito deve corrispondere a un elemento distinto dell'array workout.items."
            )
        elif not prompt_parts:
            prompt_parts.append(
                "Estrai la scheda di allenamento dalle immagini allegate includendo TUTTI gli esercizi e circuiti in workout.items."
            )

        combined_query = f"{user_text or ''} {conversation_context or ''}"
        if current_workout:
            combined_query += " " + " ".join(
                f"{i.exercise_name} {i.exercise_display_it} {i.notes}" for i in current_workout.items
            )
        subset_catalog = build_relevant_exercises_subset(combined_query, max_items=130)
        sys_instruction = SYSTEM_PROMPT_BASE.format(subset_catalog=subset_catalog)

        contents_parts.append("\n\n".join(prompt_parts))

        last_err = None
        analysis_schema = _get_enhanced_analysis_schema()
        for model_name in MODEL_CHAIN:
            try:
                response = self.client.models.generate_content(
                    model=model_name,
                    contents=contents_parts,
                    config=types.GenerateContentConfig(
                        system_instruction=sys_instruction,
                        response_mime_type="application/json",
                        response_schema=analysis_schema,
                        max_output_tokens=8192,
                        thinking_config=types.ThinkingConfig(thinking_level="minimal"),
                    ),
                )
                result = AIAnalysisResult.model_validate_json(response.text)
                defaulted = validate_and_snap_garmin_exercises(result.workout)
                if force_single_workout and result.workout and result.workout.items:
                    result.status = "ready_for_preview"
                elif result.status == "needs_missing_info" and result.workout and result.workout.items:
                    result.status = "ready_for_preview"
                if defaulted and result.status == "ready_for_preview":
                    nota_def = f" _(Recupero impostato a 60s di default per: {', '.join(defaulted)}; scrivimi se vuoi cambiarlo)_"
                    if nota_def not in (result.assistant_message or ""):
                        result.assistant_message = (result.assistant_message or "Ecco l'anteprima dell'allenamento!") + nota_def
                return result
            except Exception as e:
                logger.warning("Errore modello %s: %s", model_name, e)
                last_err = e
                continue

        raise RuntimeError(f"Errore chiamata Gemini: {last_err}") from last_err


