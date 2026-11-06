"""
Telegram Webhook Handler per Vercel Serverless (WSGI / HTTP Request Handler).
Compatibile con l'infrastruttura Python Serverless di Vercel.
"""
from __future__ import annotations

import asyncio
import base64
import json
import logging
import os
import re
import sys
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler
from pathlib import Path
from typing import Any, Optional

# Configura path per trovare garmin_core
BASE_DIR = Path(__file__).resolve().parent.parent
if str(BASE_DIR) not in sys.path:
    sys.path.insert(0, str(BASE_DIR))

from garmin_core.ai_parser import GarminAIParser
from garmin_core.coach_plan import (
    VOLPE_WEEK_CONFIG,
    WEEK_CONFIG,
    build_coach_workout,
    build_volpe_running_workout,
    detect_coach_seduta_from_name,
    garmin_json_to_proposal,
)
from garmin_core.garmin_client import GarminWorkoutManager
from garmin_core.weight_tracker import (
    apply_weights_to_garmin,
    format_weights_bot_message,
    scan_and_sync_recent_activities,
)
from garmin_core.workout_schema import (
    AIAnalysisResult,
    WorkoutProposal,
    format_workout_preview,
)

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger("vercel_webhook")


def get_token() -> str:
    return os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()


def get_allowed_user_id() -> Optional[int]:
    val = os.environ.get("TELEGRAM_USER_ID", "").strip()
    return int(val) if val and val.isdigit() else None


def tg_api_call(method: str, payload: dict[str, Any]) -> dict[str, Any]:
    """Invia una chiamata sincrona alle API di Telegram."""
    token = get_token()
    url = f"https://api.telegram.org/bot{token}/{method}"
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
        logger.error(f"Errore chiamata Telegram {method}: {e}")
        return {"ok": False, "error": str(e)}


def download_file(file_path: str) -> bytes:
    token = get_token()
    url = f"https://api.telegram.org/file/bot{token}/{file_path}"
    req = urllib.request.Request(url, headers={"User-Agent": "TelegramBot"})
    with urllib.request.urlopen(req, timeout=20) as resp:
        return resp.read()


def download_photo_by_id(file_id: str) -> Optional[bytes]:
    res = tg_api_call("getFile", {"file_id": file_id})
    if res.get("ok"):
        file_path = res["result"].get("file_path")
        if file_path:
            try:
                return download_file(file_path)
            except Exception as e:
                logger.error(f"Errore download_file {file_path}: {e}")
    return None


def extract_file_ids_from_message(msg: dict[str, Any]) -> list[str]:
    """Estrae i file_id Telegram memorizzati nel link invisibile del messaggio."""
    import urllib.parse
    for entity in msg.get("entities", []):
        if entity.get("type") == "text_link":
            url = entity.get("url", "")
            if "garmin.bot/?ids=" in url:
                parsed = urllib.parse.urlparse(url)
                qs = urllib.parse.parse_qs(parsed.query)
                raw_ids = qs.get("ids", [""])[0]
                if raw_ids:
                    return [i.strip() for i in raw_ids.split(",") if i.strip()]
    text = msg.get("text", "")
    if "garmin.bot/?ids=" in text:
        import re
        match = re.search(r"https://garmin\.bot/\?ids=([^\)\s]+)", text)
        if match:
            return [i.strip() for i in match.group(1).split(",") if i.strip()]
    return []


def build_preview_keyboard(
    has_queue: bool = False,
    queue_remaining: int = 0,
    coach_seduta: Optional[str] = None,
    is_editing_existing: bool = False,
) -> dict[str, Any]:
    buttons: list[list[dict[str, Any]]] = []
    if is_editing_existing or coach_seduta in ("A", "B", "C", "VOLPE"):
        buttons.append([
            {"text": "💾 Salva e Aggiorna su Garmin", "callback_data": "action:upload_replace"},
        ])
    else:
        upload_text = f"✅ Carica su Garmin ({queue_remaining} rimanenti)" if has_queue and queue_remaining > 0 else "✅ Carica su Garmin"
        buttons.append([
            {"text": upload_text, "callback_data": "action:upload"},
            {"text": "🔄 Sostituisci vecchio", "callback_data": "action:upload_replace"},
        ])

    if coach_seduta in ("A", "B", "C"):
        buttons.append([
            {"text": "📅 W1 (Carico)", "callback_data": f"coach_w:{coach_seduta}:1"},
            {"text": "📅 W2 (Scarico)", "callback_data": f"coach_w:{coach_seduta}:2"},
            {"text": "📅 W3 (Carico)", "callback_data": f"coach_w:{coach_seduta}:3"},
            {"text": "📅 W4 (Scarico)", "callback_data": f"coach_w:{coach_seduta}:4"},
        ])
        buttons.append([
            {"text": "📅 W5 (Carico)", "callback_data": f"coach_w:{coach_seduta}:5"},
            {"text": "📅 W6 (Interm.)", "callback_data": f"coach_w:{coach_seduta}:6"},
            {"text": "📅 W7 (Carico)", "callback_data": f"coach_w:{coach_seduta}:7"},
            {"text": "📅 W8 (Scarico)", "callback_data": f"coach_w:{coach_seduta}:8"},
        ])
    elif coach_seduta == "VOLPE":
        buttons.append([
            {"text": "🏃 W1 (4x400)", "callback_data": "coach_w:VOLPE:1"},
            {"text": "🏃 W2 (3x600)", "callback_data": "coach_w:VOLPE:2"},
            {"text": "🏃 W3 (4x400)", "callback_data": "coach_w:VOLPE:3"},
        ])
        buttons.append([
            {"text": "🏃 W4 (5x400)", "callback_data": "coach_w:VOLPE:4"},
            {"text": "🏃 W5 (4x400)", "callback_data": "coach_w:VOLPE:5"},
            {"text": "🛷 W6 (Traino 30%)", "callback_data": "coach_w:VOLPE:6"},
        ])
        buttons.append([
            {"text": "🏃 W7 (4x400)", "callback_data": "coach_w:VOLPE:7"},
            {"text": "🛷 W8 (Traino 35%)", "callback_data": "coach_w:VOLPE:8"},
            {"text": "🏃 W9 (4x400)", "callback_data": "coach_w:VOLPE:9"},
        ])
    buttons.append([
        {"text": "➕ +1 Serie a tutti", "callback_data": "qmod:sets_plus"},
        {"text": "➖ -1 Serie a tutti", "callback_data": "qmod:sets_minus"},
    ])
    buttons.append([
        {"text": "⏱️ Recupero 60s", "callback_data": "qmod:rest_60"},
        {"text": "⏱️ Recupero 90s", "callback_data": "qmod:rest_90"},
    ])
    if has_queue and queue_remaining > 0:
        buttons.append([
            {"text": "⏭️ Salta questo giorno e vai al prossimo", "callback_data": "queue:skip"},
        ])
    buttons.append([
        {"text": "📋 Torna alla Lista", "callback_data": "list:open"},
        {"text": "🗑️ Annulla", "callback_data": "action:cancel"},
    ])
    return {"inline_keyboard": buttons}


def build_coach_week_keyboard(seduta: str) -> dict[str, Any]:
    """Tastiera interattiva per scegliere la settimana W1..W8 (A, B, C, ALL) oppure W1..W9 (VOLPE)."""
    s = seduta.upper()
    rows: list[list[dict[str, Any]]] = []
    if s == "VOLPE":
        for w in range(1, 9, 2):
            w1_info = VOLPE_WEEK_CONFIG[w]
            w2_info = VOLPE_WEEK_CONFIG[w + 1]
            rows.append([
                {"text": f"📅 {w1_info['short']}", "callback_data": f"coach_w:VOLPE:{w}"},
                {"text": f"📅 {w2_info['short']}", "callback_data": f"coach_w:VOLPE:{w+1}"},
            ])
        w9_info = VOLPE_WEEK_CONFIG[9]
        rows.append([
            {"text": f"📅 {w9_info['short']}", "callback_data": "coach_w:VOLPE:9"},
        ])
    else:
        for w in range(1, 9, 2):
            w1_info = WEEK_CONFIG[w]
            w2_info = WEEK_CONFIG[w + 1]
            rows.append([
                {"text": f"📅 {w1_info['short']}", "callback_data": f"coach_w:{s}:{w}"},
                {"text": f"📅 {w2_info['short']}", "callback_data": f"coach_w:{s}:{w+1}"},
            ])
    rows.append([
        {"text": "📋 Torna alla Lista Garmin", "callback_data": "list:open"},
        {"text": "❌ Chiudi", "callback_data": "list:close"},
    ])
    return {"inline_keyboard": rows}


def build_coach_program_main_keyboard() -> dict[str, Any]:
    """Menu rapido per cambiare settimana al programma Palestra (W1-W8) o Corsa e traino Volpe (W1-W9)."""
    return {
        "inline_keyboard": [
            [
                {"text": "🏋️ Palestra: Tutte e 3 (Lun A + Mer B + Ven C) [W1–W8]", "callback_data": "coach_menu:ALL"},
            ],
            [
                {"text": "🏃🛷 Corsa e traino Volpe [W1–W9]", "callback_data": "coach_menu:VOLPE"},
            ],
            [
                {"text": "📋 Apri Lista Garmin", "callback_data": "list:open"},
                {"text": "❌ Chiudi", "callback_data": "list:close"},
            ],
        ]
    }


def build_album_choice_keyboard() -> dict[str, Any]:
    return {
        "inline_keyboard": [
            [
                {"text": "🏋️ Allenamento Unico (unisci le foto)", "callback_data": "album:single"},
            ],
            [
                {"text": "📑 Più Allenamenti Separati (giorni diversi)", "callback_data": "album:multi"},
            ],
            [
                {"text": "🗑️ Annulla", "callback_data": "action:cancel"},
            ],
        ]
    }


def build_duplicate_keyboard() -> dict[str, Any]:
    return {
        "inline_keyboard": [
            [
                {"text": "🔄 Sostituisci quello vecchio", "callback_data": "action:upload_replace"},
            ],
            [
                {"text": "➕ Crea comunque come nuovo", "callback_data": "action:upload_new"},
                {"text": "🗑️ Annulla", "callback_data": "action:cancel"},
            ],
        ]
    }


def build_workout_selection_keyboard(titles: list[str]) -> dict[str, Any]:
    buttons = []
    for idx, title in enumerate(titles):
        buttons.append([{"text": f"📅 {title}", "callback_data": f"select_day:{idx}"}])
    buttons.append([{"text": "🗑️ Annulla", "callback_data": "action:cancel"}])
    return {"inline_keyboard": buttons}


def format_workout_list_message(
    workouts: list[dict[str, Any]], deleted_note: str = ""
) -> tuple[str, dict[str, Any]]:
    lines = [
        "📋 *I tuoi allenamenti salvati su Garmin Connect:*",
        "_(Tocca ✏️ *Modifica* per modificare un allenamento o cambiare settimana `W1–W8`, oppure 🗑️ per eliminarlo)_",
    ]
    if deleted_note:
        lines.append(f"\n{deleted_note}\n")
    else:
        lines.append("")

    buttons: list[list[dict[str, Any]]] = []
    for w in workouts:
        w_id = w.get("workoutId")
        name = w.get("workoutName", "Senza nome")
        sport = (w.get("sportType") or {}).get("sportTypeKey", "")
        icon = "🏋️" if sport == "strength_training" else ("🔥" if sport == "cardio_training" else "🏃")
        lines.append(f"• {icon} *{name}* (`{w_id}`)")
        short_name = name if len(name) <= 18 else name[:16] + ".."
        buttons.append([
            {"text": f"✏️ Modifica: {short_name}", "callback_data": f"edit_w:{w_id}"},
            {"text": "🗑️ Elimina", "callback_data": f"del_w:{w_id}"},
        ])

    buttons.append([
        {"text": "⚖️ Gestione Pesi & Carichi", "callback_data": "weights:open"},
        {"text": "❌ Chiudi lista", "callback_data": "list:close"},
    ])
    return "\n".join(lines), {"inline_keyboard": buttons}



def safe_edit_text(chat_id: int, message_id: int, text: str, reply_markup: Optional[dict[str, Any]] = None) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "chat_id": chat_id,
        "message_id": message_id,
        "text": text,
        "parse_mode": "Markdown",
    }
    if reply_markup is not None:
        payload["reply_markup"] = reply_markup
    res = tg_api_call("editMessageText", payload)
    if not res.get("ok"):
        payload.pop("parse_mode", None)
        res = tg_api_call("editMessageText", payload)
    return res


def safe_reply_text(chat_id: int, text: str, reply_markup: Optional[dict[str, Any]] = None) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "chat_id": chat_id,
        "text": text,
        "parse_mode": "Markdown",
    }
    if reply_markup:
        payload["reply_markup"] = reply_markup
    res = tg_api_call("sendMessage", payload)
    if not res.get("ok"):
        payload.pop("parse_mode", None)
        res = tg_api_call("sendMessage", payload)
    return res


def safe_delete_message(chat_id: int, message_id: int) -> None:
    """Cancella un messaggio da Telegram in modo sicuro senza sollevare eccezioni bloccanti."""
    if not message_id:
        return
    try:
        tg_api_call("deleteMessage", {"chat_id": chat_id, "message_id": message_id})
    except Exception as e:
        logger.debug(f"Impossibile eliminare messaggio {message_id}: {e}")


def save_cloud_proposal(workout: Optional[WorkoutProposal]) -> None:
    p = Path("/tmp/last_proposal.tmp.json")
    try:
        if workout is None:
            if p.exists():
                p.unlink()
        else:
            p.write_text(workout.model_dump_json(indent=2), encoding="utf-8")
    except Exception as e:
        logger.warning(f"Errore save_cloud_proposal: {e}")


def load_cloud_proposal() -> Optional[WorkoutProposal]:
    p = Path("/tmp/last_proposal.tmp.json")
    try:
        if p.exists():
            return WorkoutProposal.model_validate_json(p.read_text(encoding="utf-8"))
    except Exception as e:
        logger.warning(f"Errore load_cloud_proposal: {e}")
    return None


def save_cloud_session(
    raw_text: Optional[str] = None,
    detected_titles: Optional[list[str]] = None,
    workout_queue: Optional[list[str]] = None,
    queue_index: Optional[int] = None,
    album_photos_b64: Optional[list[str]] = None,
    preview_message_id: Optional[int] = None,
) -> None:
    p = Path("/tmp/last_session.tmp.json")
    try:
        if raw_text is None and detected_titles is None and workout_queue is None and queue_index is None and album_photos_b64 is None and preview_message_id is None:
            if p.exists():
                p.unlink()
            return
        data = {}
        if p.exists():
            try:
                data = json.loads(p.read_text(encoding="utf-8"))
            except Exception:
                pass
        if raw_text is not None:
            data["last_raw_text"] = raw_text
        if detected_titles is not None:
            data["detected_titles"] = detected_titles
        if workout_queue is not None:
            data["workout_queue"] = workout_queue
        if queue_index is not None:
            data["queue_index"] = queue_index
        if album_photos_b64 is not None:
            data["album_photos_b64"] = album_photos_b64
        if preview_message_id is not None:
            data["preview_message_id"] = preview_message_id
        p.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    except Exception as e:
        logger.warning(f"Errore save_cloud_session: {e}")


def load_cloud_session() -> dict[str, Any]:
    p = Path("/tmp/last_session.tmp.json")
    try:
        if p.exists():
            return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        pass
    return {}


def process_analysis_result(
    chat_id: int,
    message_id: int,
    result: AIAnalysisResult,
    is_editing_existing: bool = False,
) -> None:
    if result.extracted_ocr_text:
        save_cloud_session(raw_text=result.extracted_ocr_text)

    if result.workout is not None:
        save_cloud_proposal(result.workout)

    meta = load_cloud_session()
    queue = meta.get("workout_queue", [])
    q_idx = meta.get("queue_index", 0)
    has_queue = len(queue) > 1 and q_idx < len(queue)
    queue_remaining = len(queue) - 1 - q_idx if has_queue else 0

    if result.status == "needs_workout_selection" and result.detected_workout_titles:
        save_cloud_session(detected_titles=result.detected_workout_titles)
        text = (
            f"🗂 *Ho trovato più allenamenti nella scheda:*\n\n"
            f"{result.assistant_message}\n\n"
            "👇 *Tocca il pulsante del giorno che vuoi preparare adesso* (oppure scrivilo in chat):"
        )
        safe_edit_text(
            chat_id,
            message_id,
            text,
            reply_markup=build_workout_selection_keyboard(result.detected_workout_titles),
        )
        return

    if result.status == "needs_missing_info":
        preview_part = ""
        if result.workout:
            preview_part = format_workout_preview(result.workout) + "\n\n"
        text = (
            f"{preview_part}"
            f"❓ *Informazione mancante:*\n{result.assistant_message}\n\n"
            "✍️ _Rispondimi direttamente qui in chat (es. \"metti 60 secondi di recupero a tutti\")._"
        )
        safe_edit_text(chat_id, message_id, text)
        return

    if result.workout is None:
        safe_edit_text(chat_id, message_id, result.assistant_message)
        return

    preview_text = format_workout_preview(result.workout)
    queue_banner = ""
    if has_queue:
        queue_banner = f"📍 *Allenamento {q_idx + 1} di {len(queue)}* (`{queue[q_idx]}`)\n\n"

    coach_detected = detect_coach_seduta_from_name(result.workout.workout_name)
    coach_seduta = coach_detected[0] if coach_detected else None
    editing_mode = is_editing_existing or bool(coach_seduta)

    action_line = (
        "• Premi **💾 Salva e Aggiorna su Garmin** per sovrascrivere questo allenamento sull'orologio.\n"
        if editing_mode
        else "• Premi **✅ Carica su Garmin** (o **🔄 Sostituisci vecchio**) per inviarlo all'orologio.\n"
    )
    full_text = (
        f"{queue_banner}"
        f"{preview_text}\n\n"
        f"💬 {result.assistant_message}\n\n"
        "👉 *Cosa vuoi fare?*\n"
        f"{action_line}"
        "• Usa i **bottoni qui sotto** (`W1–W8`, `+1/-1 Serie`, `Recupero`) oppure **scrivimi in chat** qualsiasi modifica a parole tue!"
    )
    safe_edit_text(
        chat_id,
        message_id,
        full_text,
        reply_markup=build_preview_keyboard(
            has_queue=has_queue,
            queue_remaining=queue_remaining,
            coach_seduta=coach_seduta,
            is_editing_existing=editing_mode,
        ),
    )
    save_cloud_session(preview_message_id=message_id)


def proceed_next_queued_workout(chat_id: int, message_id: int) -> None:
    """Passa al prossimo allenamento nella coda sequenziale."""
    meta = load_cloud_session()
    queue = meta.get("workout_queue", [])
    q_idx = meta.get("queue_index", 0) + 1
    raw_text = meta.get("last_raw_text", "")

    if q_idx >= len(queue):
        save_cloud_session(workout_queue=[], queue_index=0)
        safe_reply_text(chat_id, "🏁 *Tutti gli allenamenti della scheda sono stati completati e gestiti!* Ottimo lavoro!")
        return

    save_cloud_session(queue_index=q_idx)
    next_title = queue[q_idx]
    wait_msg = safe_reply_text(chat_id, f"⏳ Preparo l'allenamento *{q_idx + 1} di {len(queue)}*: `{next_title}`...")
    new_msg_id = wait_msg.get("result", {}).get("message_id", message_id)

    try:
        parser = GarminAIParser()
        result = parser.analyze_input(
            user_text=f"Estrai SOLO l'allenamento '{next_title}' dalla scheda precedente.",
            conversation_context=raw_text if raw_text else None,
            force_single_workout=True,
        )
        process_analysis_result(chat_id, new_msg_id, result)
    except Exception as e:
        logger.exception("Errore caricamento prossimo allenamento in coda")
        safe_edit_text(chat_id, new_msg_id, f"❌ Errore durante l'estrazione di `{next_title}`: `{e}`")


def handle_update(update: dict[str, Any]) -> None:
    """Gestisce un aggiornamento Telegram ricevuto dal webhook."""
    # Gestione Callback Query (bottoni)
    if "callback_query" in update:
        cq = update["callback_query"]
        cq_id = cq.get("id")
        from_user = cq.get("from", {})
        user_id = from_user.get("id")
        allowed_id = get_allowed_user_id()
        if allowed_id and user_id != allowed_id:
            tg_api_call("answerCallbackQuery", {"callback_query_id": cq_id, "text": "Non autorizzato"})
            return

        data = cq.get("data", "")
        msg = cq.get("message", {})
        chat_id = msg.get("chat", {}).get("id")
        message_id = msg.get("message_id")

        if not data.startswith("del_w:") and data != "list:close":
            tg_api_call("answerCallbackQuery", {"callback_query_id": cq_id})

        if data == "action:cancel":
            save_cloud_proposal(None)
            save_cloud_session(None, None, [], 0, [])
            try:
                buf_file = Path(f"/tmp/album_{chat_id}.json")
                if buf_file.exists():
                    buf_file.unlink()
            except Exception:
                pass
            safe_edit_text(chat_id, message_id, "🗑️ Operazione annullata e cestino foto svuotato. Mandami pure una nuova scheda quando vuoi!")
            return

        if data == "queue:skip":
            safe_edit_text(chat_id, message_id, "⏭️ Allenamento saltato.")
            proceed_next_queued_workout(chat_id, message_id)
            return

        if data == "list:open":
            safe_edit_text(chat_id, message_id, "🔄 Lettura dei tuoi allenamenti da Garmin Connect...")
            mgr = GarminWorkoutManager()
            try:
                workouts = mgr.list_workouts(15)
                if not workouts:
                    safe_edit_text(chat_id, message_id, "📭 Non ci sono allenamenti salvati sul tuo Garmin Connect.")
                    return
                text_body, keyboard = format_workout_list_message(workouts)
                safe_edit_text(chat_id, message_id, text_body, reply_markup=keyboard)
            except Exception as e:
                safe_edit_text(chat_id, message_id, f"❌ Errore recupero lista Garmin: `{e}`")
            return

        if data == "weights:open":
            text_body, keyboard = format_weights_bot_message()
            safe_edit_text(chat_id, message_id, text_body, reply_markup=keyboard)
            return

        if data == "sync_w:now":
            safe_edit_text(chat_id, message_id, "🔄 Scansione attività recenti su Garmin Connect ed estrazione carichi...")
            mgr = GarminWorkoutManager()
            try:
                results = scan_and_sync_recent_activities(mgr, max_activities=15, notify_telegram=False)
                text_body, keyboard = format_weights_bot_message()
                note = (
                    f"✅ *Sincronizzazione completata!* (Trovate {len(results)} sedute)\n\n"
                    if results
                    else "ℹ️ *Nessun nuovo carico rispetto all'ultima sincronizzazione.*\n\n"
                )
                safe_edit_text(chat_id, message_id, note + text_body, reply_markup=keyboard)
            except Exception as e:
                logger.exception("Errore sync_w:now")
                safe_edit_text(chat_id, message_id, f"❌ Errore durante la sincronizzazione pesi: `{e}`")
            return

        if data.startswith("apply_w:"):
            parts = data.split(":")
            sed = parts[1].upper()
            w_arg = int(parts[2]) if len(parts) > 2 and parts[2].isdigit() else 0
            safe_edit_text(chat_id, message_id, f"⏳ Applico i pesi registrati alla *Seduta {sed}* su Garmin Connect...")
            mgr = GarminWorkoutManager()
            try:
                res = apply_weights_to_garmin(mgr, seduta=sed, week=(w_arg if w_arg > 0 else None))
                w_name = res.get("workout_name", f"Seduta {sed}")
                safe_edit_text(
                    chat_id,
                    message_id,
                    f"🎉 *Carichi applicati con successo!*\n\n"
                    f"🏋️ *{w_name}* è stato aggiornato su Garmin Connect con i tuoi carichi registrati sull'orologio.\n\n"
                    f"⌚ _Sincronizza l'orologio tramite l'app Garmin Connect per trovare i pesi pronti alla prossima esecuzione!_",
                    reply_markup={
                        "inline_keyboard": [
                            [{"text": "⚖️ Gestione Pesi & Carichi", "callback_data": "weights:open"}],
                            [{"text": "📋 Torna alla Lista", "callback_data": "list:open"}],
                            [{"text": "❌ Chiudi", "callback_data": "list:close"}],
                        ]
                    },
                )
            except Exception as e:
                logger.exception("Errore applicazione pesi a Garmin")
                safe_edit_text(chat_id, message_id, f"❌ Errore durante l'aggiornamento dell'allenamento su Garmin:\n`{e}`")
            return

        if data.startswith("ignore_w:"):
            safe_edit_text(
                chat_id,
                message_id,
                "👌 *Notifica ignorata.*\n\n"
                "I carichi restano salvati nel database. Puoi visualizzarli o applicarli in qualsiasi momento digitando /pesi.",
            )
            return

        if data == "coach_prog:main":
            safe_edit_text(
                chat_id,
                message_id,
                "📅 *Cambio Settimana Rapido*\n\n"
                "Quale programma vuoi aggiornare alla nuova settimana?",
                reply_markup=build_coach_program_main_keyboard(),
            )
            return

        if data.startswith("coach_menu:"):
            sed = data.split(":", 1)[1].upper()
            if sed == "VOLPE":
                safe_edit_text(
                    chat_id,
                    message_id,
                    "🏃🛷 *Corsa e traino Volpe (9 Settimane W1–W9):*\n\n"
                    "Tocca la settimana da impostare _(ogni recupero include il timer effettivo + attesa tasto LAP)_:\n"
                    "• **W1, W3, W5, W7, W9 (Scarico)**: `4×400m` @RPE 3–4 (rec 90\" + Lap)\n"
                    "• **W2 (Carico)**: `3×600m` in progressione @RPE 4→6 (rec 2'00\" + Lap)\n"
                    "• **W4 (Carico Volume)**: `5×400m` @RPE 4–6 (rec 1'45\" + Lap)\n"
                    "• **W6 (Carico Traino 30% PC)**: `4×15m Slitta (+22.5 kg)` — rec 3'30\" + Lap\n"
                    "• **W8 (Carico Traino 35% PC)**: `4×15m Slitta (+26.5 kg)` — rec 3'30\" + Lap",
                    reply_markup=build_coach_week_keyboard("VOLPE"),
                )
                return

            target_label = (
                "le tue 3 sedute Palestra (Lunedì A, Mercoledì B, Venerdì C)"
                if sed == "ALL"
                else f"la Seduta {sed}"
            )
            safe_edit_text(
                chat_id,
                message_id,
                f"📅 *Cambio Settimana ({target_label}):*\n\n"
                "Tocca la settimana a cui vuoi passare e aggiornerò direttamente i tuoi allenamenti già salvati su Garmin:\n"
                "• **W1, W3, W5, W7**: Settimane di *Carico*\n"
                "• **W2, W4, W8**: Settimane di *Scarico* (+mobilità dolce e core)\n"
                "• **W6**: Settimana *Intermedia* (consolidamento)",
                reply_markup=build_coach_week_keyboard(sed),
            )
            return

        if data.startswith("coach_w:"):
            parts = data.split(":")
            sed = parts[1].upper()
            w_num = int(parts[2])

            if sed == "VOLPE":
                v_info = VOLPE_WEEK_CONFIG.get(w_num, VOLPE_WEEK_CONFIG[1])
                prop = build_volpe_running_workout(w_num)
                save_cloud_proposal(prop)
                ai_res = AIAnalysisResult(
                    status="ready_for_preview",
                    detected_workout_titles=[],
                    extracted_ocr_text="",
                    assistant_message=(
                        f"✅ Ho impostato *{prop.workout_name}* ({v_info['label']}: `{v_info['dose_str']}`). "
                        "Premi **💾 Salva e Aggiorna su Garmin** per sostituire la settimana precedente sull'orologio!"
                    ),
                    workout=prop,
                )
                process_analysis_result(chat_id, message_id, ai_res, is_editing_existing=True)
                return

            w_info = WEEK_CONFIG.get(w_num, WEEK_CONFIG[1])

            if sed == "ALL":
                safe_edit_text(
                    chat_id,
                    message_id,
                    f"🚀 *Aggiorno Lunedì (A), Mercoledì (B) e Venerdì (C) alla {w_info['label']}* su Garmin Connect...",
                )
                mgr = GarminWorkoutManager()
                uploaded_summary: list[str] = []
                try:
                    for s_letter in ("A", "B", "C"):
                        prop = build_coach_workout(s_letter, w_num)
                        res = mgr.upload_proposal(prop, replace_existing=True)
                        uploaded_summary.append(f"✅ *{res.get('workoutName')}* (aggiornato)")
                    safe_edit_text(
                        chat_id,
                        message_id,
                        f"🎉 *Tutte e 3 le sedute sono state aggiornate alla Settimana W{w_num} ({w_info['type']})!*\n\n"
                        + "\n".join(uploaded_summary)
                        + "\n\n📱 _Sincronizza l'app Garmin Connect per trovarle pronte sull'orologio!_",
                        reply_markup={"inline_keyboard": [[{"text": "📋 Torna alla Lista Garmin", "callback_data": "list:open"}]]},
                    )
                except Exception as e:
                    logger.exception("Errore aggiornamento multiplo coach_w:ALL")
                    safe_edit_text(chat_id, message_id, f"❌ Errore durante l'aggiornamento su Garmin: `{e}`")
                return

            prop = build_coach_workout(sed, w_num)
            save_cloud_proposal(prop)
            ai_res = AIAnalysisResult(
                status="ready_for_preview",
                detected_workout_titles=[],
                extracted_ocr_text="",
                assistant_message=(
                    f"✅ Ho impostato *{prop.workout_name}* ({w_info['label']}: `{w_info['dose_str']}`). "
                    "Premi **💾 Salva e Aggiorna su Garmin** per confermare l'aggiornamento!"
                ),
                workout=prop,
            )
            process_analysis_result(chat_id, message_id, ai_res, is_editing_existing=True)
            return

        if data.startswith("edit_w:"):
            w_id = data.split(":", 1)[1]
            safe_edit_text(chat_id, message_id, f"🔄 Apro l'allenamento `{w_id}` per modificarlo...")
            mgr = GarminWorkoutManager()
            try:
                detail = mgr.get_workout_detail(w_id)
                proposal = garmin_json_to_proposal(detail)
                save_cloud_proposal(proposal)
                save_cloud_session(preview_message_id=message_id)
                coach_det = detect_coach_seduta_from_name(proposal.workout_name)
                coach_sed = coach_det[0] if coach_det else None
                if coach_sed == "VOLPE":
                    hint = (
                        "Stai modificando *Corsa e traino Volpe*! "
                        "Tocca direttamente una settimana (**W1–W9**) qui sotto per passare subito a `4×400m`, `3×600m`, `5×400m` o `Traino 30%/35% PC`, "
                        "oppure scrivimi in chat cosa vuoi cambiare, poi premi **💾 Salva e Aggiorna su Garmin**."
                    )
                elif coach_sed:
                    hint = (
                        f"Stai modificando la *Seduta {coach_sed}*! Tocca direttamente una settimana (**W1–W8**) qui sotto per cambiarne serie/ripetizioni/note, "
                        "oppure usa `+1/-1 Serie`, `Recupero` o scrivimi in chat cosa vuoi cambiare, poi premi **💾 Salva e Aggiorna su Garmin**."
                    )
                else:
                    hint = (
                        "Stai modificando questo allenamento già salvato su Garmin! Usa i tasti rapidi (`+1/-1 Serie`, `Recupero 60s/90s`) "
                        "o scrivimi in chat cosa cambiare, poi premi **💾 Salva e Aggiorna su Garmin**."
                    )
                ai_res = AIAnalysisResult(
                    status="ready_for_preview",
                    detected_workout_titles=[],
                    extracted_ocr_text="",
                    assistant_message=hint,
                    workout=proposal,
                )
                process_analysis_result(chat_id, message_id, ai_res, is_editing_existing=True)
            except Exception as e:
                logger.exception(f"Errore caricamento workout {w_id} per modifica")
                safe_edit_text(chat_id, message_id, f"❌ Impossibile aprire l'allenamento `{w_id}`: `{e}`")
            return

        if data.startswith("qmod:"):
            mod_cmd = data.split(":", 1)[1]
            proposal = load_cloud_proposal()
            if not proposal:
                safe_edit_text(chat_id, message_id, "⚠️ Nessun allenamento attivo da modificare. Apri `/lista` e tocca *✏️ Modifica*!")
                return

            mod_desc = ""
            if mod_cmd == "sets_plus":
                for it in proposal.items:
                    if it.item_type == "exercise_sets":
                        it.sets = max(1, (it.sets or 2) + 1)
                    elif it.item_type == "circuit":
                        it.circuit_rounds = max(1, (it.circuit_rounds or 2) + 1)
                mod_desc = "➕ Aggiunta 1 serie a tutti gli esercizi!"
            elif mod_cmd == "sets_minus":
                for it in proposal.items:
                    if it.item_type == "exercise_sets":
                        it.sets = max(1, (it.sets or 2) - 1)
                    elif it.item_type == "circuit":
                        it.circuit_rounds = max(1, (it.circuit_rounds or 2) - 1)
                mod_desc = "➖ Ridotta di 1 serie su tutti gli esercizi!"
            elif mod_cmd == "rest_60":
                for it in proposal.items:
                    if it.item_type == "exercise_sets":
                        it.rest_seconds = 60
                    elif it.item_type == "circuit":
                        it.circuit_rest_between_rounds = 60
                mod_desc = "⏱️ Recupero impostato a 60s per tutti gli esercizi!"
            elif mod_cmd == "rest_90":
                for it in proposal.items:
                    if it.item_type == "exercise_sets":
                        it.rest_seconds = 90
                    elif it.item_type == "circuit":
                        it.circuit_rest_between_rounds = 90
                mod_desc = "⏱️ Recupero impostato a 90s per tutti gli esercizi!"

            save_cloud_proposal(proposal)
            ai_res = AIAnalysisResult(
                status="ready_for_preview",
                detected_workout_titles=[],
                extracted_ocr_text="",
                assistant_message=f"{mod_desc} Premi **💾 Salva e Aggiorna su Garmin** per confermare.",
                workout=proposal,
            )
            process_analysis_result(chat_id, message_id, ai_res, is_editing_existing=True)
            return

        if data.startswith("album:"):
            choice = data.split(":", 1)[1]
            buf_file = Path(f"/tmp/album_{chat_id}.json")
            file_ids: list[str] = []
            album_caption = ""
            if buf_file.exists():
                try:
                    d_alb = json.loads(buf_file.read_text(encoding="utf-8"))
                    file_ids = list(d_alb.get("file_ids", []))
                    album_caption = d_alb.get("caption", "")
                    buf_file.unlink()
                except Exception:
                    pass

            for fid in extract_file_ids_from_message(msg):
                if fid not in file_ids:
                    file_ids.append(fid)

            images_list: list[bytes] = []
            if file_ids:
                safe_edit_text(chat_id, message_id, f"⚡ Scarico in parallelo {len(file_ids)} foto e avvio l'analisi rapida con Gemini Flash...")
                with ThreadPoolExecutor(max_workers=10) as pool:
                    downloaded = list(pool.map(download_photo_by_id, file_ids))
                images_list = [b for b in downloaded if b]
            else:
                meta = load_cloud_session()
                photos_b64 = meta.get("album_photos_b64", [])
                for b in photos_b64:
                    try:
                        images_list.append(base64.b64decode(b))
                    except Exception:
                        pass

            if not images_list:
                safe_edit_text(chat_id, message_id, "⚠️ Foto scadute o non trovate. Rimandale pure in chat!")
                return

            # Azzeriamo eventuale vecchia sessione per non contaminare le nuove foto con vecchi allenamenti
            save_cloud_proposal(None)
            save_cloud_session(None, None, [], 0, [])

            if choice == "single":
                try:
                    parser = GarminAIParser()
                    result = parser.analyze_input(
                        user_text=album_caption if album_caption else None,
                        images_list=images_list,
                        force_single_workout=True,
                    )
                    process_analysis_result(chat_id, message_id, result)
                except Exception as e:
                    logger.exception("Errore unione album singolo")
                    safe_edit_text(chat_id, message_id, f"❌ Errore durante l'analisi: `{e}`")
                return

            elif choice == "multi":
                try:
                    parser = GarminAIParser()
                    ocr_result = parser.analyze_input(
                        user_text=(
                            "Individua TUTTI i giorni/allenamenti distinti presenti in queste foto, "
                            "elenca i loro titoli in detected_workout_titles, trascrivi fedelmente tutto il testo completo "
                            "di tutti gli allenamenti in extracted_ocr_text, e compila già nel campo workout il PRIMO allenamento completo della lista."
                        ),
                        images_list=images_list,
                    )
                    titles = ocr_result.detected_workout_titles
                    if not titles:
                        titles = ["Allenamento 1", "Allenamento 2"]

                    full_ocr = ocr_result.extracted_ocr_text or album_caption
                    save_cloud_session(
                        raw_text=full_ocr,
                        workout_queue=titles,
                        queue_index=0,
                        album_photos_b64=[],
                    )
                    if ocr_result.workout and ocr_result.workout.items:
                        ocr_result.status = "ready_for_preview"
                        process_analysis_result(chat_id, message_id, ocr_result)
                    else:
                        safe_edit_text(chat_id, message_id, f"📑 Trovati {len(titles)} allenamenti! Preparo il primo: *{titles[0]}*...")
                        first_res = parser.analyze_input(
                            user_text=f"Estrai SOLO l'allenamento '{titles[0]}' dalla scheda seguente.",
                            conversation_context=full_ocr,
                            force_single_workout=True,
                        )
                        process_analysis_result(chat_id, message_id, first_res)
                except Exception as e:
                    logger.exception("Errore flusso multi album")
                    safe_edit_text(chat_id, message_id, f"❌ Errore: `{e}`")
                return

        if data == "list:close":
            tg_api_call("answerCallbackQuery", {"callback_query_id": cq_id, "text": "Lista chiusa"})
            try:
                res = tg_api_call("deleteMessage", {"chat_id": chat_id, "message_id": message_id})
                if not res.get("ok"):
                    safe_edit_text(
                        chat_id,
                        message_id,
                        "📋 *Pannello allenamenti chiuso.*\n_Puoi riaprire la lista in qualsiasi momento con /lista._",
                    )
            except Exception:
                safe_edit_text(
                    chat_id,
                    message_id,
                    "📋 *Pannello allenamenti chiuso.*\n_Puoi riaprire la lista in qualsiasi momento con /lista._",
                )
            return

        if data.startswith("del_w:"):
            w_id = data.split(":", 1)[1]
            mgr = GarminWorkoutManager()
            try:
                mgr.delete_workout(w_id)
                tg_api_call("answerCallbackQuery", {"callback_query_id": cq_id, "text": f"✅ Eliminato ID {w_id}!"})
            except Exception as e:
                logger.warning(f"Errore eliminazione workout {w_id}: {e}")
                tg_api_call("answerCallbackQuery", {"callback_query_id": cq_id, "text": f"⚠️ Errore: {e}", "show_alert": True})

            try:
                workouts = mgr.list_workouts(15)
            except Exception as e:
                safe_edit_text(chat_id, message_id, f"❌ Errore durante l'aggiornamento della lista: {e}")
                return

            if not workouts:
                safe_edit_text(
                    chat_id,
                    message_id,
                    "🗑️ *Allenamento eliminato!*\n\n📭 Non ci sono più allenamenti salvati sul tuo Garmin Connect.",
                )
                return

            text_body, keyboard = format_workout_list_message(
                workouts, deleted_note=f"✅ _Eliminato con successo:_ `{w_id}`"
            )
            safe_edit_text(chat_id, message_id, text_body, reply_markup=keyboard)
            return

        if data.startswith("select_day:"):
            idx = int(data.split(":", 1)[1])
            meta = load_cloud_session()
            titles = meta.get("detected_titles", [])
            chosen_title = titles[idx] if 0 <= idx < len(titles) else f"Giorno {idx + 1}"
            safe_edit_text(chat_id, message_id, f"⏳ Estraggo l'allenamento *{chosen_title}*...")

            try:
                parser = GarminAIParser()
                raw_text = meta.get("last_raw_text", "")
                result = parser.analyze_input(
                    user_text=f"Estrai SOLO l'allenamento '{chosen_title}' dalla scheda precedente.",
                    conversation_context=raw_text if raw_text else None,
                    force_single_workout=True,
                )
                process_analysis_result(chat_id, message_id, result)
            except Exception as e:
                logger.exception("Errore selezione giorno")
                safe_edit_text(chat_id, message_id, f"❌ Errore: `{e}`")
            return

        if data in ("action:upload", "action:upload_replace", "action:upload_new"):
            proposal = load_cloud_proposal()
            if not proposal:
                safe_edit_text(chat_id, message_id, "⚠️ Nessun allenamento in memoria da caricare. Rimandami la scheda!")
                return

            mgr = GarminWorkoutManager()
            if data == "action:upload":
                try:
                    existing = mgr.find_workouts_by_name(proposal.workout_name)
                    if existing:
                        old_ids = ", ".join(str(w.get("workoutId")) for w in existing)
                        safe_edit_text(
                            chat_id,
                            message_id,
                            f"⚠️ *Attenzione:* Sul tuo Garmin Connect esiste già un allenamento chiamato:\n"
                            f"`{proposal.workout_name}` (ID: `{old_ids}`).\n\n"
                            "Come preferisci procedere?",
                            reply_markup=build_duplicate_keyboard(),
                        )
                        return
                except Exception as e:
                    safe_edit_text(chat_id, message_id, f"❌ Errore di connessione a Garmin Connect: {e}")
                    return

            replace = data == "action:upload_replace"
            safe_edit_text(chat_id, message_id, f"🚀 Caricamento di *{proposal.workout_name}* su Garmin Connect in corso...")
            try:
                res = mgr.upload_proposal(proposal, replace)
                replaced_note = (
                    f"\n🔄 _Sostituito il vecchio allenamento (ID: {', '.join(map(str, res['deletedIds']))})._"
                    if res.get("deletedIds")
                    else ""
                )
                safe_edit_text(
                    chat_id,
                    message_id,
                    f"🎉 *Allenamento caricato con successo su Garmin Connect!*\n\n"
                    f"🏷 *Nome:* `{res.get('workoutName')}`\n"
                    f"🆔 *ID Garmin:* `{res.get('workoutId')}`"
                    f"{replaced_note}\n\n"
                    "📱 _Apri l'app Garmin Connect e sincronizza l'orologio per trovarlo pronto!_",
                )
                save_cloud_proposal(None)

                # Se fa parte di una sequenza di allenamenti, passa automaticamente al prossimo!
                meta = load_cloud_session()
                queue = meta.get("workout_queue", [])
                q_idx = meta.get("queue_index", 0)
                if queue and q_idx < len(queue) - 1:
                    proceed_next_queued_workout(chat_id, message_id)
                else:
                    save_cloud_session(None, None, [], 0, [])
            except Exception as e:
                logger.exception("Errore upload Garmin")
                safe_edit_text(chat_id, message_id, f"❌ Errore durante il caricamento su Garmin: `{e}`")
            return

    # Gestione Messaggi (Testo / Foto / Comandi)
    if "message" in update:
        msg = update["message"]
        chat_id = msg.get("chat", {}).get("id")
        user_id = msg.get("from", {}).get("id")
        allowed_id = get_allowed_user_id()
        if allowed_id and user_id != allowed_id:
            safe_reply_text(chat_id, "⛔ Bot privato. Non sei autorizzato a usare questo assistente.")
            return

        text = (msg.get("text") or msg.get("caption") or "").strip()

        cmd = text.lower().split()[0] if text else ""
        if cmd in ("/start", "/help") or cmd.startswith(("/start@", "/help@")):
            save_cloud_proposal(None)
            save_cloud_session(None, None, [], 0, [])
            try:
                buf_file = Path(f"/tmp/album_{chat_id}.json")
                if buf_file.exists():
                    buf_file.unlink()
            except Exception:
                pass
            mgr = GarminWorkoutManager()
            try:
                garmin_name = mgr.get_user_name()
                status_msg = f"✅ Connesso a Garmin Connect come *{garmin_name}*"
            except Exception as e:
                status_msg = f"⚠️ Stato Garmin Connect: `{e}`"

            welcome = (
                "👋 *Ciao Francesco! Sono il tuo Garmin AI Workout Assistant (Serverless Cloud 24/7).*\n\n"
                f"{status_msg}\n\n"
                "📸 *Come usarmi:*\n"
                "1. Inviami **una o più foto** della scheda (anche in più invii!) o scrivimi il **testo dell'allenamento**.\n"
                "2. Tocca **🏋️ Allenamento Unico** o **📑 Più Allenamenti Separati**.\n"
                "3. Ti mostrerò l'**anteprima completa**.\n"
                "4. Potrai confermare con **✅ Carica su Garmin** oppure scrivermi in chat qualsiasi modifica.\n\n"
                "🛠 *Comandi (digita `/` per il menu rapido):*\n"
                "• `/lista` — Vedi i tuoi allenamenti salvati su Garmin, **modificali (✏️)** (o cambia settimana `W1–W8` a una seduta) o eliminali (`🗑️`)\n"
                "• `/settimana` — Passa tutte e 3 le sedute (Lunedì A, Mercoledì B, Venerdì C) a un'altra settimana (`W1–W8`) con un clic\n"
                "• `/pesi` — Visualizza e sincronizza i carichi registrati dagli allenamenti svolti sull'orologio\n"
                "• `/annulla` — Azzera l'allenamento o le foto in attesa"
            )
            safe_reply_text(chat_id, welcome)
            return

        if cmd in ("/pesi", "/carichi", "/peso") or cmd.startswith(("/pesi@", "/carichi@", "/peso@")):
            text_body, keyboard = format_weights_bot_message()
            safe_reply_text(chat_id, text_body, reply_markup=keyboard)
            return

        if cmd == "/annulla" or cmd.startswith("/annulla@"):
            save_cloud_proposal(None)
            save_cloud_session(None, None, [], 0, [])
            try:
                buf_file = Path(f"/tmp/album_{chat_id}.json")
                if buf_file.exists():
                    buf_file.unlink()
            except Exception:
                pass
            safe_reply_text(chat_id, "🗑️ Sessione e foto in attesa azzerate. Mandami pure una nuova foto o testo quando vuoi!")
            return

        if cmd in ("/programma", "/settimana", "/scheda") or cmd.startswith(("/programma@", "/settimana@", "/scheda@")):
            safe_reply_text(
                chat_id,
                "📅 *Cambio Settimana Rapido*\n\n"
                "Scegli quale programma aggiornare alla nuova settimana:\n"
                "• **🏋️ Palestra (Lun A + Mer B + Ven C)**: Settimane `W1–W8`\n"
                "• **🏃🛷 Corsa e traino Volpe**: Settimane `W1–W9`\n\n"
                "_(Oppure usa `/lista` ➔ `✏️ Modifica` su un singolo allenamento)_:",
                reply_markup=build_coach_program_main_keyboard(),
            )
            return

        if cmd in ("/lista", "/list") or cmd.startswith(("/lista@", "/list@")):
            wait_res = safe_reply_text(chat_id, "🔄 Lettura degli allenamenti dal tuo account Garmin Connect...")
            w_msg_id = wait_res.get("result", {}).get("message_id")
            mgr = GarminWorkoutManager()
            try:
                workouts = mgr.list_workouts(15)
            except Exception as e:
                logger.exception("Errore recupero lista allenamenti Garmin")
                if w_msg_id:
                    safe_edit_text(chat_id, w_msg_id, f"❌ Errore durante il recupero da Garmin Connect:\n`{e}`")
                else:
                    safe_reply_text(chat_id, f"❌ Errore durante il recupero da Garmin Connect:\n`{e}`")
                return

            if not workouts:
                if w_msg_id:
                    safe_edit_text(chat_id, w_msg_id, "📭 Non ci sono allenamenti salvati sul tuo Garmin Connect.")
                else:
                    safe_reply_text(chat_id, "📭 Non ci sono allenamenti salvati sul tuo Garmin Connect.")
                return

            text_body, keyboard = format_workout_list_message(workouts)
            safe_edit_text(chat_id, w_msg_id, text_body, reply_markup=keyboard)
            return


        # Cestino Universale Foto: raccoglie qualsiasi numero di foto (singole, verticali, orizzontali o in più invii)
        # senza avviare Gemini finché l'utente non preme "Allenamento Unico" o "Più Allenamenti Separati".
        if "photo" in msg:
            photos_arr = msg["photo"]
            best_photo = photos_arr[-2] if len(photos_arr) >= 2 and max(photos_arr[-2].get("width", 0), photos_arr[-2].get("height", 0)) >= 700 else photos_arr[-1]
            f_id = best_photo.get("file_id")

            buf_file = Path(f"/tmp/album_{chat_id}.json")
            album_data: dict[str, Any] = {
                "file_ids": [],
                "caption": text,
                "prompt_msg_id": 0,
                "last_ts": time.time(),
            }
            if buf_file.exists():
                try:
                    old_d = json.loads(buf_file.read_text(encoding="utf-8"))
                    # Mantiene il cestino aperto per 15 minuti in modo da unire più invii consecutivi
                    if time.time() - old_d.get("last_ts", 0) < 900:
                        album_data = old_d
                        album_data["last_ts"] = time.time()
                        if text and not album_data.get("caption"):
                            album_data["caption"] = text
                except Exception:
                    pass

            if f_id and f_id not in album_data["file_ids"]:
                album_data["file_ids"].append(f_id)

            file_ids = album_data["file_ids"]
            count = len(file_ids)
            # Backup URL invisibile (ultimi 18 ID per rispettare il limite di 2048 caratteri di Telegram)
            joined_ids = ",".join(file_ids[-18:])
            invisible_tag = f"[\u200b](https://garmin.bot/?ids={joined_ids})"

            count_str = f"1 foto ricevuta" if count == 1 else f"{count} foto ricevute"
            prompt_text = (
                f"📸 *{count_str} nel cestino!*\n"
                "_(Puoi inviarne altre oppure cliccare qui sotto per avviare l'analisi)_\n\n"
                "Come preferisci elaborarle?"
                f"{invisible_tag}"
            )
            keyboard = build_album_choice_keyboard()

            prompt_msg_id = album_data.get("prompt_msg_id")
            if not prompt_msg_id:
                res = safe_reply_text(chat_id, prompt_text, reply_markup=keyboard)
                new_id = res.get("result", {}).get("message_id")
                if new_id:
                    album_data["prompt_msg_id"] = new_id
            else:
                # Aggiorna il contatore sul messaggio già inviato (senza inviare nuovi messaggi se Telegram applica rate-limit)
                safe_edit_text(chat_id, prompt_msg_id, prompt_text, reply_markup=keyboard)

            try:
                buf_file.write_text(json.dumps(album_data), encoding="utf-8")
            except Exception:
                pass
            return

        current_workout = load_cloud_proposal()
        meta = load_cloud_session()

        # Se l'utente sta modificando un allenamento esistente, cancelliamo la vecchia anteprima dalla chat!
        if current_workout is not None and meta.get("preview_message_id"):
            safe_delete_message(chat_id, meta["preview_message_id"])
            save_cloud_session(preview_message_id=0)

        wait_prompt = "🤖 Applico le modifiche richieste all'allenamento..." if current_workout else "🤖 Analizzo con Gemini e preparo l'allenamento Garmin..."
        wait_res = safe_reply_text(chat_id, wait_prompt)
        w_msg_id = wait_res.get("result", {}).get("message_id")

        try:
            parser = GarminAIParser()
            conv_context = meta.get("last_raw_text") if current_workout is None else None

            result = parser.analyze_input(
                user_text=text if text else None,
                images_list=None,
                current_workout=current_workout,
                conversation_context=conv_context,
            )
            process_analysis_result(chat_id, w_msg_id, result)
        except Exception as e:
            logger.exception("Errore analisi AI")
            safe_edit_text(chat_id, w_msg_id, f"❌ Errore durante l'analisi: `{e}`")


def _extract_garmin_day_wellness(client: Any, req_date: str) -> dict:
    import datetime
    sleep_score = 0
    sleep_dur = 0
    sleep_start = 0
    sleep_end = 0
    deep_sec = 0
    light_sec = 0
    rem_sec = 0
    awake_sec = 0
    avg_resp = 0.0
    sleep_levels = []
    hr_samples = []

    try:
        sleep_raw = client.get_sleep_data(req_date)
        dto = sleep_raw.get("dailySleepDTO", {})
        sleep_score = dto.get("sleepScores", {}).get("overall", {}).get("value") or 0
        sleep_dur = dto.get("sleepTimeSeconds") or 0
        sleep_start = (dto.get("sleepStartTimestampGMT") or 0) // 1000
        sleep_end = (dto.get("sleepEndTimestampGMT") or 0) // 1000
        deep_sec = dto.get("deepSleepSeconds") or 0
        light_sec = dto.get("lightSleepSeconds") or 0
        rem_sec = dto.get("remSleepSeconds") or 0
        awake_sec = dto.get("awakeSleepSeconds") or 0
        avg_resp = float(dto.get("averageRespirationValue") or 0.0)

        # Fasi dettagliate (sleepLevels)
        for lvl in sleep_raw.get("sleepLevels", []):
            s_iso = lvl.get("startGMT")
            e_iso = lvl.get("endGMT")
            act = lvl.get("activityLevel")
            stage_str = "light"
            if act == 0.0: stage_str = "deep"
            elif act == 2.0: stage_str = "rem"
            elif act == 3.0: stage_str = "awake"
            if s_iso and e_iso:
                try:
                    s_dt = datetime.datetime.fromisoformat(s_iso).replace(tzinfo=datetime.timezone.utc)
                    e_dt = datetime.datetime.fromisoformat(e_iso).replace(tzinfo=datetime.timezone.utc)
                    sleep_levels.append({
                        "stage": stage_str,
                        "start_epoch": int(s_dt.timestamp()),
                        "end_epoch": int(e_dt.timestamp())
                    })
                except Exception:
                    pass

        # Campioni cardiaci notturni (sleepHeartRate)
        for hr in sleep_raw.get("sleepHeartRate", []):
            val = hr.get("value")
            ms = hr.get("startGMT")
            if val and ms:
                hr_samples.append({
                    "epoch": ms // 1000,
                    "bpm": int(val)
                })
    except Exception as e_s:
        logger.warning(f"Errore lettura sonno Garmin ({req_date}): {e_s}")

    hrv_val = 0.0
    try:
        hrv_raw = client.get_hrv_data(req_date)
        hrv_val = float(hrv_raw.get("hrvSummary", {}).get("lastNightAvg") or 0.0)
    except Exception as e_h:
        logger.warning(f"Errore lettura HRV Garmin ({req_date}): {e_h}")

    steps = 0
    act_kcal = 0.0
    dist_m = 0.0
    rhr = 0
    try:
        stats = client.get_user_summary(req_date)
        steps = stats.get("totalSteps") or 0
        act_kcal = float(stats.get("activeKilocalories") or 0.0)
        dist_m = float(stats.get("totalDistanceMeters") or 0.0)
        rhr = stats.get("restingHeartRate") or 0
    except Exception as e_st:
        logger.warning(f"Errore lettura stats Garmin ({req_date}): {e_st}")

    return {
        "date": req_date,
        "sleep_score": sleep_score,
        "sleep_duration_seconds": sleep_dur,
        "sleep_start_epoch": sleep_start,
        "sleep_end_epoch": sleep_end,
        "deep_sleep_seconds": deep_sec,
        "light_sleep_seconds": light_sec,
        "rem_sleep_seconds": rem_sec,
        "awake_seconds": awake_sec,
        "avg_respiration": avg_resp,
        "hrv_rmssd": hrv_val,
        "resting_hr": rhr,
        "vo2_max": 0.0,
        "steps": steps,
        "active_calories": act_kcal,
        "distance_meters": dist_m,
        "sleep_levels": sleep_levels,
        "heart_rate_samples": hr_samples,
    }


def app(environ: dict, start_response: Any) -> list[bytes]:
    """Interfaccia WSGI standard per Vercel Python Serverless (Telegram + REST API per APK)."""
    method = environ.get("REQUEST_METHOD", "GET")
    path = environ.get("PATH_INFO", "")

    # 1. Endpoint REST GET per APK Android
    if method == "GET":
        if path.endswith("/api/workouts"):
            try:
                mgr = GarminWorkoutManager()
                workouts = mgr.list_workouts(limit=15)
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(workouts).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/workouts")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/workout_detail"):
            try:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                w_id = parsed_qs.get("workout_id", [""])[0]
                if not w_id:
                    start_response("400 Bad Request", [("Content-Type", "application/json")])
                    return [b'{"error": "Parametro workout_id mancante"}']
                mgr = GarminWorkoutManager()
                detail = mgr.get_workout_detail(w_id)
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(detail).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/workout_detail")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/wellness"):
            try:
                import datetime
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                req_date = parsed_qs.get("date", [datetime.date.today().isoformat()])[0]
                days_param = int(parsed_qs.get("days", [1])[0])

                mgr = GarminWorkoutManager()
                client = mgr.connect()

                if days_param > 1:
                    base_d = datetime.date.fromisoformat(req_date)
                    history_list = []
                    for i in range(min(days_param, 14)):
                        cur_d_str = (base_d - datetime.timedelta(days=i)).isoformat()
                        day_res = _extract_garmin_day_wellness(client, cur_d_str)
                        history_list.append(day_res)
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(history_list).encode("utf-8")]
                else:
                    wellness_payload = _extract_garmin_day_wellness(client, req_date)
                    start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                    return [json.dumps(wellness_payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/wellness")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        if path.endswith("/api/weights"):
            try:
                from garmin_core.weight_tracker import load_saved_weights, get_exercise_display_name
                saved = load_saved_weights()

                display_list = []
                by_seduta = saved.get("by_seduta", {})
                for sed_key in ("A", "B", "C"):
                    sed_info = by_seduta.get(sed_key, {})
                    w_dict = sed_info.get("weights", {})
                    s_date = sed_info.get("date", "")
                    for k, kg in w_dict.items():
                        cat = k.split(":")[0] if ":" in k else ""
                        if kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
                            continue
                        name = get_exercise_display_name(k)
                        display_list.append({
                            "exercise": name,
                            "weight_kg": float(kg),
                            "seduta": sed_key,
                            "date": s_date
                        })

                if not display_list and saved.get("by_exercise"):
                    for k, kg in saved["by_exercise"].items():
                        cat = k.split(":")[0] if ":" in k else ""
                        if kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
                            continue
                        name = get_exercise_display_name(k)
                        display_list.append({
                            "exercise": name,
                            "weight_kg": float(kg),
                            "seduta": None,
                            "date": ""
                        })

                payload = {
                    "last_synced_at": saved.get("last_synced_at"),
                    "by_seduta": by_seduta,
                    "display_list": display_list
                }
                start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
                return [json.dumps(payload).encode("utf-8")]
            except Exception as e:
                logger.exception("Errore GET /api/weights")
                start_response("500 Internal Server Error", [("Content-Type", "application/json")])
                return [json.dumps({"error": str(e)}).encode("utf-8")]

        start_response("200 OK", [("Content-Type", "text/plain; charset=utf-8")])
        return [b"Garmin AI Workout Webhook Online (Vercel Serverless)"]

    # 2. Endpoint POST (Telegram Webhook o Caricamento Allenamenti da APK)
    try:
        content_length = int(environ.get("CONTENT_LENGTH", 0) or 0)
    except (ValueError, TypeError):
        content_length = 0

    request_body = environ["wsgi.input"].read(content_length) if content_length > 0 else b"{}"

    if path.endswith("/api/upload_workout"):
        try:
            prop_data = json.loads(request_body.decode("utf-8"))
            proposal = WorkoutProposal.model_validate(prop_data)
            mgr = GarminWorkoutManager()
            res = mgr.upload_proposal(proposal, replace_existing=True)
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(res).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/upload_workout")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/delete_workout"):
        try:
            del_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            w_id = del_data.get("workout_id")
            if not w_id:
                qs = environ.get("QUERY_STRING", "")
                parsed_qs = urllib.parse.parse_qs(qs)
                w_id = parsed_qs.get("workout_id", [""])[0]
            if not w_id:
                start_response("400 Bad Request", [("Content-Type", "application/json")])
                return [b'{"error": "Parametro workout_id mancante"}']
            mgr = GarminWorkoutManager()
            mgr.delete_workout(w_id)
        except Exception as e:
            logger.exception("Errore POST /api/delete_workout")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    if path.endswith("/api/apply_plan_week"):
        try:
            req_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            plan = req_data.get("plan", "PALESTRA").upper()
            week = int(req_data.get("week", 1))
            seduta = req_data.get("seduta", "ALL").upper()
            replace_existing = bool(req_data.get("replace_existing", True))

            mgr = GarminWorkoutManager()
            uploaded_workouts: list[str] = []

            if plan == "VOLPE":
                v_info = VOLPE_WEEK_CONFIG.get(week, VOLPE_WEEK_CONFIG[1])
                prop = build_volpe_running_workout(week)
                res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                w_name = res.get("workoutName", prop.workout_name)
                uploaded_workouts.append(w_name)
                msg = f"✅ Scheda '{w_name}' (W{week}: {v_info['label']}) caricata con successo su Garmin Connect!"
            else:
                # PALESTRA
                from garmin_core.weight_tracker import load_saved_weights
                saved = load_saved_weights()
                w_map = {k: v.get("weight_kg", 0.0) for k, v in saved.get("exercises", {}).items() if isinstance(v, dict)}

                w_info = WEEK_CONFIG.get(week, WEEK_CONFIG[1])
                if seduta == "ALL":
                    for s_letter in ("A", "B", "C"):
                        prop = build_coach_workout(s_letter, week, weights_map=w_map)
                        res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                        uploaded_workouts.append(res.get("workoutName", prop.workout_name))
                    msg = f"✅ Settimana W{week} ({w_info['label']}) completata: Sedute A, B e C caricate su Garmin Connect!"
                else:
                    prop = build_coach_workout(seduta, week, weights_map=w_map)
                    res = mgr.upload_proposal(prop, replace_existing=replace_existing)
                    w_name = res.get("workoutName", prop.workout_name)
                    uploaded_workouts.append(w_name)
                    msg = f"✅ Seduta {seduta} Settimana W{week} ({w_info['label']}) caricata su Garmin Connect!"

            resp_payload = {
                "status": "ok",
                "message": msg,
                "workouts": uploaded_workouts,
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/apply_plan_week")
            start_response("500 Internal Server Error", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps({"status": "error", "message": str(e)}).encode("utf-8")]

    if path.endswith("/api/sync_weights"):
        try:
            from garmin_core.weight_tracker import (
                scan_and_sync_recent_activities,
                load_saved_weights,
                get_exercise_display_name,
            )
            mgr = GarminWorkoutManager()
            results = scan_and_sync_recent_activities(mgr, max_activities=15, notify_telegram=False)
            saved = load_saved_weights()

            display_list = []
            by_seduta = saved.get("by_seduta", {})
            for sed_key in ("A", "B", "C"):
                sed_info = by_seduta.get(sed_key, {})
                w_dict = sed_info.get("weights", {})
                s_date = sed_info.get("date", "")
                for k, kg in w_dict.items():
                    cat = k.split(":")[0] if ":" in k else ""
                    if kg <= 0.0 and cat in ("INDOOR_BIKE", "WARM_UP", "SHRUG", "CARDIO"):
                        continue
                    name = get_exercise_display_name(k)
                    display_list.append({
                        "exercise": name,
                        "weight_kg": float(kg),
                        "seduta": sed_key,
                        "date": s_date
                    })

            new_count = len(results)
            msg = (
                f"✅ Scansione completata: rilevati carichi per {new_count} allenamenti recenti!"
                if new_count > 0
                else "ℹ️ Nessuna nuova attività registrata. Carichi già aggiornati."
            )

            resp_payload = {
                "status": "ok",
                "message": msg,
                "new_activities_count": new_count,
                "display_list": display_list,
                "last_synced_at": saved.get("last_synced_at")
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/sync_weights")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"status": "error", "message": str(e)}).encode("utf-8")]

    if path.endswith("/api/apply_weights"):
        try:
            from garmin_core.weight_tracker import apply_weights_to_garmin
            req_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            seduta = req_data.get("seduta", "ALL").upper()
            week = int(req_data.get("week", 0))

            mgr = GarminWorkoutManager()
            applied_names = []

            if seduta == "ALL":
                for s_letter in ("A", "B", "C"):
                    res = apply_weights_to_garmin(mgr, seduta=s_letter, week=(week if week > 0 else None))
                    applied_names.append(res.get("workout_name", f"Seduta {s_letter}"))
            else:
                res = apply_weights_to_garmin(mgr, seduta=seduta, week=(week if week > 0 else None))
                applied_names.append(res.get("workout_name", f"Seduta {seduta}"))

            resp_payload = {
                "status": "ok",
                "message": f"🎉 Carichi applicati su Garmin Connect per: {', '.join(applied_names)}!",
                "workouts": applied_names
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/apply_weights")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"status": "error", "message": str(e)}).encode("utf-8")]

    if path.endswith("/api/ai_chat"):
        try:
            chat_data = json.loads(request_body.decode("utf-8")) if request_body else {}
            prompt = chat_data.get("prompt", "")
            image_b64 = chat_data.get("image_base64")
            history = chat_data.get("chat_history", [])

            image_bytes = None
            if image_b64:
                image_bytes = base64.b64decode(image_b64)

            parser = GarminAIParser()
            ctx = "\n".join([f"{role}: {text}" for role, text in history]) if history else None
            result = parser.analyze_input(
                user_text=prompt if prompt else None,
                image_bytes=image_bytes,
                conversation_context=ctx
            )

            resp_payload = {
                "response": result.assistant_message or "Analisi completata con successo.",
                "status": result.status,
                "proposal": result.workout.model_dump() if result.workout else None
            }
            start_response("200 OK", [("Content-Type", "application/json; charset=utf-8")])
            return [json.dumps(resp_payload).encode("utf-8")]
        except Exception as e:
            logger.exception("Errore POST /api/ai_chat")
            start_response("500 Internal Server Error", [("Content-Type", "application/json")])
            return [json.dumps({"error": str(e)}).encode("utf-8")]

    # Fallback standard: Webhook Telegram
    try:
        update = json.loads(request_body.decode("utf-8"))
        handle_update(update)
    except Exception as e:
        logger.exception("Errore gestione update webhook WSGI")

    start_response("200 OK", [("Content-Type", "application/json")])
    return [b'{"status": "ok"}']


handler = app
Handler = app

