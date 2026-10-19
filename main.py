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
from http.server import BaseHTTPRequestHandler
from pathlib import Path
from typing import Any, Optional

# Configura path per trovare garmin_core
BASE_DIR = Path(__file__).resolve().parent.parent
if str(BASE_DIR) not in sys.path:
    sys.path.insert(0, str(BASE_DIR))

from garmin_core.ai_parser import GarminAIParser
from garmin_core.garmin_client import GarminWorkoutManager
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


def build_preview_keyboard(has_queue: bool = False, queue_remaining: int = 0) -> dict[str, Any]:
    upload_text = f"✅ Carica su Garmin ({queue_remaining} rimanenti)" if has_queue and queue_remaining > 0 else "✅ Carica su Garmin"
    buttons = [
        [
            {"text": upload_text, "callback_data": "action:upload"},
        ]
    ]
    if has_queue and queue_remaining > 0:
        buttons.append([
            {"text": "⏭️ Salta questo giorno e vai al prossimo", "callback_data": "queue:skip"},
        ])
    buttons.append([
        {"text": "🗑️ Annulla tutto", "callback_data": "action:cancel"},
    ])
    return {"inline_keyboard": buttons}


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
        "📋 *Allenamenti salvati su Garmin Connect:*",
        "_(Tocca 🗑️ per eliminare gli allenamenti che non ti servono più, oppure premi Chiudi al termine)_",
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
        short_name = name if len(name) <= 24 else name[:21] + "..."
        buttons.append([{"text": f"🗑️ Elimina: {short_name}", "callback_data": f"del_w:{w_id}"}])

    buttons.append([{"text": "❌ Chiudi lista", "callback_data": "list:close"}])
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


def process_analysis_result(chat_id: int, message_id: int, result: AIAnalysisResult) -> None:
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

    full_text = (
        f"{queue_banner}"
        f"{preview_text}\n\n"
        f"💬 {result.assistant_message}\n\n"
        "👉 *Va bene così o vuoi modificare qualcosa?*\n"
        "• Premi **✅ Carica su Garmin** per inviarlo all'orologio.\n"
        "• Oppure **scrivimi qui sotto** cosa cambiare (es. _\"cambia il nome\"_, _\"metti 90s di pausa\"_, _\"aggiungi 10 kg\"_)."
    )
    safe_edit_text(
        chat_id,
        message_id,
        full_text,
        reply_markup=build_preview_keyboard(has_queue=has_queue, queue_remaining=queue_remaining),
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
            safe_edit_text(chat_id, message_id, "🗑️ Operazione annullata. Mandami pure una nuova scheda quando vuoi!")
            return

        if data == "queue:skip":
            safe_edit_text(chat_id, message_id, "⏭️ Allenamento saltato.")
            proceed_next_queued_workout(chat_id, message_id)
            return

        if data.startswith("album:"):
            choice = data.split(":", 1)[1]
            meta = load_cloud_session()
            photos_b64 = meta.get("album_photos_b64", [])
            images_list: list[bytes] = []
            if photos_b64:
                import base64
                for b in photos_b64:
                    try:
                        images_list.append(base64.b64decode(b))
                    except Exception:
                        pass

            # Se la memoria locale è vuota, recuperiamo i file_id direttamente dal messaggio Telegram!
            if not images_list:
                file_ids = extract_file_ids_from_message(msg)
                for fid in file_ids:
                    img_bytes = download_photo_by_id(fid)
                    if img_bytes:
                        images_list.append(img_bytes)

            if not images_list and not meta.get("last_raw_text"):
                safe_edit_text(chat_id, message_id, "⚠️ Foto scadute o non trovate. Rimandale pure in chat!")
                return

            if choice == "single":
                safe_edit_text(chat_id, message_id, "🤖 Unisco le foto ed estraggo un unico allenamento completo...")
                try:
                    parser = GarminAIParser()
                    result = parser.analyze_input(
                        images_list=images_list if images_list else None,
                        conversation_context=meta.get("last_raw_text"),
                    )
                    process_analysis_result(chat_id, message_id, result)
                except Exception as e:
                    logger.exception("Errore unione album singolo")
                    safe_edit_text(chat_id, message_id, f"❌ Errore durante l'analisi: `{e}`")
                return

            elif choice == "multi":
                safe_edit_text(chat_id, message_id, "🔍 Analizzo le foto e individuo i singoli allenamenti distinti...")
                try:
                    parser = GarminAIParser()
                    ocr_result = parser.analyze_input(
                        user_text="Individua TUTTI i giorni/allenamenti distinti presenti in questa scheda e rispondi con status='needs_workout_selection'.",
                        images_list=images_list if images_list else None,
                        conversation_context=meta.get("last_raw_text"),
                    )
                    titles = ocr_result.detected_workout_titles
                    if not titles:
                        # Fallback se non ha rilevato giorni espliciti
                        titles = ["Giorno 1", "Giorno 2"]

                    # Imposta la coda sequenziale
                    save_cloud_session(
                        raw_text=ocr_result.extracted_ocr_text or meta.get("last_raw_text"),
                        workout_queue=titles,
                        queue_index=0,
                        album_photos_b64=[],
                    )
                    safe_edit_text(chat_id, message_id, f"📑 Trovati {len(titles)} allenamenti! Iniziamo dal primo: *{titles[0]}*...")
                    first_res = parser.analyze_input(
                        user_text=f"Estrai SOLO l'allenamento '{titles[0]}' dalla scheda precedente.",
                        conversation_context=ocr_result.extracted_ocr_text or meta.get("last_raw_text"),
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
            save_cloud_session(None, None)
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
                "1. Inviami la **foto di una scheda** o scrivimi il **testo dell'allenamento**.\n"
                "2. Se ci sono più giorni nella scheda, ti chiederò quale vuoi estrarre.\n"
                "3. Ti mostrerò l'**anteprima completa**.\n"
                "4. Potrai confermare con **✅ Carica su Garmin** oppure scrivermi in chat qualsiasi modifica.\n\n"
                "🛠 *Comandi utili:*\n"
                "• `/lista` o `/list` — Vedi ed elimina gli allenamenti salvati su Garmin\n"
                "• `/annulla` — Azzera l'allenamento in memoria"
            )
            safe_reply_text(chat_id, welcome)
            return

        if cmd == "/annulla" or cmd.startswith("/annulla@"):
            save_cloud_proposal(None)
            save_cloud_session(None, None)
            safe_reply_text(chat_id, "🗑️ Sessione azzerata. Mandami pure una nuova foto o testo quando vuoi!")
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

        # Foto o Testo Allenamento
        if "photo" in msg:
            best_photo = msg["photo"][-1]
            f_id = best_photo.get("file_id")
            media_group_id = msg.get("media_group_id")

            # --- CASO 1: Foto appartenente a un ALBUM / Invio Multiplo ---
            if media_group_id:
                buf_file = Path(f"/tmp/album_{chat_id}.json")
                album_data: dict[str, Any] = {
                    "media_group_id": media_group_id,
                    "file_ids": [],
                    "caption": text,
                    "prompt_msg_id": 0,
                    "last_ts": time.time(),
                }
                if buf_file.exists():
                    try:
                        old_d = json.loads(buf_file.read_text(encoding="utf-8"))
                        if old_d.get("media_group_id") == media_group_id:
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
                joined_ids = ",".join(file_ids)
                invisible_tag = f"[\u200b](https://garmin.bot/?ids={joined_ids})"

                count_str = f"Ricevute {count} foto" if count > 1 else "Ricevute le foto"
                prompt_text = (
                    f"📸 *{count_str} della scheda!*\n\n"
                    "Come preferisci elaborarle?"
                    f"{invisible_tag}"
                )
                keyboard = build_album_choice_keyboard()

                prompt_msg_id = album_data.get("prompt_msg_id")
                edited = False
                if prompt_msg_id:
                    res_edit = safe_edit_text(chat_id, prompt_msg_id, prompt_text, reply_markup=keyboard)
                    if res_edit.get("ok"):
                        edited = True

                if not edited:
                    res = safe_reply_text(chat_id, prompt_text, reply_markup=keyboard)
                    new_id = res.get("result", {}).get("message_id")
                    if new_id:
                        album_data["prompt_msg_id"] = new_id

                try:
                    buf_file.write_text(json.dumps(album_data), encoding="utf-8")
                except Exception:
                    pass

                save_cloud_session(raw_text=album_data.get("caption", ""))
                return

            # --- CASO 2: Foto singola isolata (nessun media_group_id) ---
            downloaded_bytes: Optional[bytes] = None
            if f_id:
                downloaded_bytes = download_photo_by_id(f_id)

            images_bytes = [downloaded_bytes] if downloaded_bytes else []
        else:
            images_bytes = []

        current_workout = load_cloud_proposal() if not images_bytes else None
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
                images_list=images_bytes if images_bytes else None,
                current_workout=current_workout,
                conversation_context=conv_context,
            )
            process_analysis_result(chat_id, w_msg_id, result)
        except Exception as e:
            logger.exception("Errore analisi AI")
            safe_edit_text(chat_id, w_msg_id, f"❌ Errore durante l'analisi: `{e}`")


def app(environ: dict, start_response: Any) -> list[bytes]:
    """Interfaccia WSGI standard per Vercel Python Serverless."""
    method = environ.get("REQUEST_METHOD", "GET")
    if method == "GET":
        start_response("200 OK", [("Content-Type", "text/plain; charset=utf-8")])
        return [b"Garmin AI Workout Webhook Online (Vercel Serverless)"]

    try:
        content_length = int(environ.get("CONTENT_LENGTH", 0) or 0)
    except (ValueError, TypeError):
        content_length = 0

    request_body = environ["wsgi.input"].read(content_length) if content_length > 0 else b"{}"
    try:
        update = json.loads(request_body.decode("utf-8"))
        handle_update(update)
    except Exception as e:
        logger.exception("Errore gestione update webhook WSGI")

    start_response("200 OK", [("Content-Type", "application/json")])
    return [b'{"status": "ok"}']


handler = app
Handler = app
