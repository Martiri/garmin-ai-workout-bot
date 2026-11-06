"""
Modulo per il tracciamento e la sincronizzazione automatica dei pesi
registrati sull'orologio Garmin durante gli allenamenti di forza.
"""
from __future__ import annotations

import json
import logging
import os
import urllib.request
from datetime import datetime
from pathlib import Path
from typing import Any, Optional

from dotenv import load_dotenv

PROJECT_ROOT = Path(__file__).resolve().parent.parent
WEIGHTS_FILE = PROJECT_ROOT / "data" / "exercise_weights.json"
ENV_PATH = PROJECT_ROOT / ".env"

load_dotenv(ENV_PATH)
logger = logging.getLogger("weight_tracker")


def get_telegram_token() -> str:
    return os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()


def get_telegram_chat_id() -> Optional[int]:
    val = os.environ.get("TELEGRAM_USER_ID", "").strip()
    return int(val) if val and val.isdigit() else None


def tg_send_message(payload: dict[str, Any]) -> dict[str, Any]:
    """Invia un messaggio sincrono alle API Telegram."""
    token = get_telegram_token()
    if not token:
        logger.warning("TELEGRAM_BOT_TOKEN non configurato.")
        return {"ok": False, "error": "Token missing"}
    url = f"https://api.telegram.org/bot{token}/sendMessage"
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=data,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except Exception as e:
        logger.error(f"Errore chiamata Telegram sendMessage: {e}")
        return {"ok": False, "error": str(e)}


def load_saved_weights() -> dict[str, Any]:
    """Carica il database persistente dei pesi da /tmp o da data/exercise_weights.json."""
    tmp_path = Path("/tmp/exercise_weights.json")
    target_path = tmp_path if tmp_path.exists() else WEIGHTS_FILE

    if not target_path.exists():
        return {
            "last_synced_at": None,
            "processed_activity_ids": [],
            "by_exercise": {},
            "by_seduta": {"A": {}, "B": {}, "C": {}},
        }
    try:
        with open(target_path, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception as e:
        logger.error(f"Errore lettura exercise_weights.json: {e}")
        return {
            "last_synced_at": None,
            "processed_activity_ids": [],
            "by_exercise": {},
            "by_seduta": {"A": {}, "B": {}, "C": {}},
        }


def save_saved_weights(data: dict[str, Any]) -> None:
    """Salva il database persistente dei pesi su /tmp e, se possibile, in data/exercise_weights.json."""
    # Salva sempre in /tmp per ambiente Serverless Vercel
    try:
        tmp_path = Path("/tmp/exercise_weights.json")
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
    except Exception as e:
        logger.warning(f"Errore salvataggio /tmp/exercise_weights.json: {e}")

    try:
        WEIGHTS_FILE.parent.mkdir(parents=True, exist_ok=True)
        with open(WEIGHTS_FILE, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False, indent=2)
    except Exception as e:
        logger.debug(f"Impossibile scrivere su {WEIGHTS_FILE} (normale su Vercel read-only filesystem): {e}")


def extract_weights_from_exercise_sets(sets_data: dict[str, Any]) -> dict[str, float]:
    """
    Estrae il peso massimo utilizzato (in kg) per ciascun esercizio (category:exercise_name)
    a partire dal dizionario restituito da client.get_activity_exercise_sets(activity_id).
    """
    ex_sets = sets_data.get("exerciseSets", [])
    weights_per_ex: dict[str, list[float]] = {}

    for s in ex_sets:
        if s.get("setType") != "ACTIVE":
            continue
        exercises = s.get("exercises", [])
        if not exercises:
            continue
        cat = exercises[0].get("category") or ""
        name = exercises[0].get("name") or ""
        if not cat or not name:
            continue
        # Salta i riscaldamenti a 0 kg (cyclette, mobilità, shrug)
        w_raw = s.get("weight")
        w_kg = (float(w_raw) / 1000.0) if w_raw is not None else 0.0
        if w_kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
            continue
        key = f"{cat}:{name}"

        weights_per_ex.setdefault(key, []).append(w_kg)

    result: dict[str, float] = {}
    for key, w_list in weights_per_ex.items():
        # Filtriamo i warmup o prove a 0.0 se ci sono serie effettive con peso > 0
        positive_weights = [w for w in w_list if w > 0.0]
        if positive_weights:
            result[key] = max(positive_weights)
        else:
            result[key] = 0.0

    return result


def get_exercise_display_name(key: str) -> str:
    """Restituisce il nome leggibile italiano dell'esercizio dal catalogo o dalla seduta."""
    from garmin_core.coach_plan import SEDUTA_META
    for s_info in SEDUTA_META.values():
        for ex in s_info.get("exercises", []):
            if f"{ex.get('category')}:{ex.get('exercise_name')}" == key:
                return ex.get("name", key)
        core = s_info.get("core", {})
        if f"{core.get('category')}:{core.get('exercise_name')}" == key:
            return core.get("name", key)
    return key


def format_weights_summary(weights: dict[str, float]) -> str:
    """Formatta l'elenco dei pesi per la notifica o il bot."""
    lines = []
    for key, kg in weights.items():
        cat = key.split(":")[0] if ":" in key else ""
        if kg == 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
            continue
        name = get_exercise_display_name(key)
        # Tronchiamo nomi troppo lunghi
        short_name = name.split(":")[0].strip() if ":" in name else name
        if len(short_name) > 35:
            short_name = short_name[:33] + ".."
        kg_str = f"*{kg:g} kg*" if kg > 0 else "_Corpo libero (0 kg)_"
        lines.append(f"• {short_name}: {kg_str}")
    return "\n".join(lines)


def format_weights_bot_message() -> tuple[str, dict[str, Any]]:
    """Formatta il messaggio per il comando /pesi con lo stato dei carichi e i pulsanti interattivi."""
    data = load_saved_weights()
    by_seduta = data.get("by_seduta", {})
    last_sync = data.get("last_synced_at")
    sync_str = last_sync[:16].replace("T", " ") if last_sync else "Mai"

    text_parts = [
        "⚖️ *Gestione Pesi & Carichi Salvati*",
        "_(Aggiornato automaticamente dai tuoi allenamenti svolti)_\n",
        f"🕒 Ultima sincronizzazione: `{sync_str}`\n",
    ]

    keyboard_rows: list[list[dict[str, str]]] = []
    has_any = False

    for s_key in ("A", "B", "C"):
        s_data = by_seduta.get(s_key, {})
        weights = s_data.get("weights", {})
        date_str = s_data.get("date") or ""
        date_display = f" ({date_str})" if date_str else ""
        if weights:
            has_any = True
            w_summary = format_weights_summary(weights)
            text_parts.append(f"🏋️ *Seduta {s_key}*{date_display}:\n{w_summary}\n")
            keyboard_rows.append([
                {"text": f"✅ Applica carichi a Seduta {s_key} su Garmin", "callback_data": f"apply_w:{s_key}:0:manual"}
            ])
        else:
            text_parts.append(f"🏋️ *Seduta {s_key}*: _Nessun carico registrato finora_\n")

    if not has_any:
        text_parts.append(
            "_Non ci sono ancora carichi registrati nelle sedute._\n"
            "Quando completi una scheda salvando i kg sull'orologio Garmin, "
            "verranno rilevati automaticamente!\n"
        )

    # Pulsanti di azione rapida
    keyboard_rows.append([
        {"text": "🔄 Sincronizza ora da Garmin", "callback_data": "sync_w:now"},
    ])
    keyboard_rows.append([
        {"text": "📋 Torna alla Lista", "callback_data": "list:open"},
        {"text": "❌ Chiudi", "callback_data": "list:close"},
    ])

    return "\n".join(text_parts), {"inline_keyboard": keyboard_rows}


def send_weight_consent_notification(
    seduta: str,
    week: int,
    activity_id: int,
    activity_name: str,
    activity_date: str,
    weights: dict[str, float],
) -> dict[str, Any]:
    """Invia una notifica Telegram con pulsanti interattivi per confermare l'aggiornamento dei pesi."""
    chat_id = get_telegram_chat_id()
    if not chat_id:
        logger.warning("Nessun TELEGRAM_USER_ID per inviare la notifica di consenso.")
        return {"ok": False, "error": "No user ID"}

    w_summary = format_weights_summary(weights)
    text = (
        f"🔔 *Rilevati nuovi carichi dall'allenamento svolto!*\n\n"
        f"🏋️ *{activity_name}*\n"
        f"📅 Data: `{activity_date}` (ID: `{activity_id}`)\n\n"
        f"📋 *Pesi registrati sull'orologio:*\n"
        f"{w_summary}\n\n"
        f"👉 *Vuoi applicare questi carichi alla Seduta {seduta} su Garmin Connect?*"
    )

    reply_markup = {
        "inline_keyboard": [
            [
                {
                    "text": f"✅ Applica a Seduta {seduta} su Garmin",
                    "callback_data": f"apply_w:{seduta}:{week}:{activity_id}",
                }
            ],
            [
                {
                    "text": "❌ Ignora per ora",
                    "callback_data": f"ignore_w:{activity_id}",
                }
            ],
        ]
    }

    return tg_send_message({
        "chat_id": chat_id,
        "text": text,
        "parse_mode": "Markdown",
        "reply_markup": reply_markup,
    })


def scan_and_sync_recent_activities(
    mgr: Any,
    max_activities: int = 10,
    force_activity_id: Optional[int] = None,
    notify_telegram: bool = True,
) -> list[dict[str, Any]]:
    """
    Ispeziona le attività recenti su Garmin Connect, estrae i pesi per ogni seduta di forza
    completata e invia la notifica Telegram di consenso.
    """
    from garmin_core.coach_plan import detect_coach_seduta_from_name

    client = mgr.connect()
    activities = client.get_activities(0, max_activities) or []
    saved_db = load_saved_weights()
    processed_ids = set(saved_db.get("processed_activity_ids", []))

    processed_results: list[dict[str, Any]] = []

    for act in activities:
        act_id = act.get("activityId")
        if not act_id:
            continue

        if force_activity_id and act_id != force_activity_id:
            continue

        if not force_activity_id and act_id in processed_ids:
            continue

        act_type = (act.get("activityType") or {}).get("typeKey", "")
        if act_type not in ("strength_training", "fitness_equipment"):
            continue

        act_name = act.get("activityName") or "Pesi"
        detected = detect_coach_seduta_from_name(act_name)
        if not detected:
            continue

        seduta, week = detected
        if seduta not in ("A", "B", "C"):
            # Per ora tracciamo i pesi sulle sedute di forza A, B, C
            continue

        try:
            sets_data = client.get_activity_exercise_sets(act_id)
            weights = extract_weights_from_exercise_sets(sets_data)
        except Exception as e:
            logger.error(f"Errore estrazione set per attività {act_id}: {e}")
            continue

        if not weights:
            continue

        # Salviamo nel database locale
        saved_db["by_exercise"].update(weights)
        saved_db["by_seduta"].setdefault(seduta, {})
        saved_db["by_seduta"][seduta] = {
            "activity_id": act_id,
            "activity_name": act_name,
            "date": act.get("startTimeLocal", "")[:10],
            "weights": weights,
        }
        if act_id not in processed_ids:
            saved_db.setdefault("processed_activity_ids", []).append(act_id)
        saved_db["last_synced_at"] = datetime.now().isoformat()
        save_saved_weights(saved_db)

        # Invio notifica di consenso su Telegram
        if notify_telegram:
            send_weight_consent_notification(
                seduta=seduta,
                week=week,
                activity_id=act_id,
                activity_name=act_name,
                activity_date=act.get("startTimeLocal", "")[:16],
                weights=weights,
            )

        processed_results.append({
            "activity_id": act_id,
            "activity_name": act_name,
            "seduta": seduta,
            "week": week,
            "weights": weights,
        })

    return processed_results


def apply_weights_to_garmin(
    mgr: Any,
    seduta: str,
    week: Optional[int] = None,
    weights_override: Optional[dict[str, float]] = None,
) -> dict[str, Any]:
    """
    Rigenera la seduta specificata con i carichi memorizzati e la aggiorna su Garmin Connect.
    """
    from garmin_core.coach_plan import build_coach_workout

    saved_db = load_saved_weights()
    weights = weights_override or saved_db.get("by_seduta", {}).get(seduta, {}).get("weights", {})
    if not weights:
        weights = saved_db.get("by_exercise", {})

    # Se la settimana non è specificata (o 0), prova a capire quale settimana è attualmente caricata su Garmin
    target_week = week if (week and week > 0) else None
    if target_week is None:
        try:
            for w in mgr.list_workouts(limit=25):
                name = w.get("workoutName", "")
                if f"Seduta {seduta}" in name:
                    import re
                    m = re.search(r"\bW([1-8])\b", name)
                    if m:
                        target_week = int(m.group(1))
                        break
        except Exception:
            pass
    if target_week is None:
        target_week = 1

    proposal = build_coach_workout(seduta=seduta, week=target_week, weights_map=weights)
    res = mgr.upload_proposal(proposal, replace_existing=True)
    return {
        "workout_name": res.get("workoutName"),
        "workout_id": res.get("workoutId"),
        "deleted_ids": res.get("deletedIds", []),
        "weights": weights,
        "week": target_week,
    }
