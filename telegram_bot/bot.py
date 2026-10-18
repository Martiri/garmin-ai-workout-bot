#!/usr/bin/env python3
"""
Bot Telegram personale per Garmin AI Workout Assistant.
- Accetta messaggi solo dal proprietario (TELEGRAM_USER_ID).
- Riceve foto o testo di schede d'allenamento.
- Se la scheda contiene più giorni/allenamenti, mostra i bottoni per scegliere quale giorno estrarre.
- Se manca il recupero, chiede all'utente di specificarlo.
- Mostra l'anteprima completa con i bottoni "✅ Carica su Garmin" e "🗑️ Annulla".
- Permette di modificare qualsiasi dettaglio semplicemente scrivendo in chat.
- Gestisce il controllo dei duplicati su Garmin Connect (chiedendo se sostituire o creare copia).
- Include il comando /lista per vedere ed eliminare gli allenamenti presenti su Garmin Connect.
"""
from __future__ import annotations

import asyncio
import logging
import os
import sys
from pathlib import Path
from typing import Any, Optional

from dotenv import load_dotenv, set_key
from telegram import InlineKeyboardButton, InlineKeyboardMarkup, Update
from telegram.constants import ParseMode
from telegram.ext import (
    Application,
    CallbackQueryHandler,
    CommandHandler,
    ContextTypes,
    MessageHandler,
    filters,
)

# Aggiunge la root del progetto al sys.path
PROJECT_ROOT = Path(__file__).resolve().parent.parent
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from garmin_core.ai_parser import GarminAIParser
from garmin_core.garmin_client import GarminWorkoutManager
from garmin_core.workout_schema import (
    AIAnalysisResult,
    WorkoutProposal,
    format_workout_preview,
)

ENV_PATH = PROJECT_ROOT / ".env"
load_dotenv(ENV_PATH)

logging.basicConfig(
    format="%(asctime)s - %(name)s - %(levelname)s - %(message)s",
    level=logging.INFO,
)
logger = logging.getLogger("garmin_telegram_bot")


def get_allowed_user_id() -> Optional[int]:
    val = os.environ.get("TELEGRAM_USER_ID", "").strip()
    if val and val.isdigit():
        return int(val)
    return None


def register_owner_user_id(user_id: int) -> None:
    """Al primo messaggio ricevuto, salva automaticamente l'ID Telegram del proprietario nel file .env."""
    os.environ["TELEGRAM_USER_ID"] = str(user_id)
    if ENV_PATH.exists():
        set_key(str(ENV_PATH), "TELEGRAM_USER_ID", str(user_id))
    logger.info(f"Registrato TELEGRAM_USER_ID del proprietario: {user_id}")


async def check_auth(update: Update) -> bool:
    """Verifica che chi scrive sia il proprietario autorizzato."""
    user = update.effective_user
    if not user:
        return False
    allowed_id = get_allowed_user_id()
    if allowed_id is None:
        # Primo accesso in assoluto: registra l'utente come unico proprietario
        register_owner_user_id(user.id)
        return True
    if user.id != allowed_id:
        logger.warning(f"Accesso negato per utente non autorizzato: {user.id} ({user.username})")
        if update.effective_message:
            await update.effective_message.reply_text("⛔ Bot privato. Non sei autorizzato a usare questo assistente.")
        return False
    return True


def build_preview_keyboard() -> InlineKeyboardMarkup:
    return InlineKeyboardMarkup([
        [
            InlineKeyboardButton("✅ Carica su Garmin", callback_data="action:upload"),
            InlineKeyboardButton("🗑️ Annulla", callback_data="action:cancel"),
        ]
    ])


def build_duplicate_keyboard() -> InlineKeyboardMarkup:
    return InlineKeyboardMarkup([
        [
            InlineKeyboardButton("🔄 Sostituisci quello vecchio", callback_data="action:upload_replace"),
        ],
        [
            InlineKeyboardButton("➕ Crea comunque come nuovo", callback_data="action:upload_new"),
            InlineKeyboardButton("🗑️ Annulla", callback_data="action:cancel"),
        ],
    ])


def build_workout_selection_keyboard(titles: list[str]) -> InlineKeyboardMarkup:
    buttons = []
    for idx, title in enumerate(titles):
        buttons.append([InlineKeyboardButton(f"📅 {title}", callback_data=f"select_day:{idx}")])
    buttons.append([InlineKeyboardButton("🗑️ Annulla", callback_data="action:cancel")])
    return InlineKeyboardMarkup(buttons)


async def cmd_start(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    context.user_data.clear()
    save_last_proposal(None)
    mgr = GarminWorkoutManager()
    try:
        garmin_name = await asyncio.to_thread(mgr.get_user_name)
        garmin_status = f"✅ Connesso a Garmin Connect come *{garmin_name}*"
    except Exception as e:
        garmin_status = f"⚠️ Stato Garmin Connect da verificare: `{e}`"

    text = (
        "👋 *Ciao Francesco! Sono il tuo Garmin AI Workout Assistant.*\n\n"
        f"{garmin_status}\n\n"
        "📸 *Come usarmi:*\n"
        "1. Inviami la **foto di una scheda** o scrivimi il **testo dell'allenamento**.\n"
        "2. Se ci sono più giorni nella scheda, ti chiederò quale vuoi estrarre.\n"
        "3. Ti mostrerò l'**anteprima completa** (con esercizi Garmin ufficiali, serie, recuperi e note).\n"
        "4. Potrai confermare con **✅ Carica su Garmin** oppure scrivermi in chat qualsiasi modifica (es. _\"metti 90s di recupero al secondo esercizio\"_).\n\n"
        "🛠 *Comandi utili:*\n"
        "• `/lista` — Vedi ed elimina gli allenamenti salvati sul tuo Garmin\n"
        "• `/annulla` — Azzera l'allenamento in corso di creazione"
    )
    await update.message.reply_text(text, parse_mode=ParseMode.MARKDOWN)


async def cmd_cancel(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    context.user_data.clear()
    save_last_proposal(None)
    await update.message.reply_text("🗑️ Sessione azzerata. Mandami pure una nuova foto o testo quando vuoi!")


async def cmd_lista(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    msg = await update.message.reply_text("🔄 Lettura degli allenamenti dal tuo account Garmin Connect...")
    mgr = GarminWorkoutManager()
    try:
        workouts = await asyncio.to_thread(mgr.list_workouts, 12)
    except Exception as e:
        await msg.edit_text(f"❌ Errore di connessione a Garmin Connect: {e}")
        return

    if not workouts:
        await msg.edit_text("📭 Non ci sono allenamenti salvati sul tuo Garmin Connect.")
        return

    lines = ["📋 *Ultimi allenamenti sul tuo Garmin Connect:*\n_(Premi 🗑️ accanto a un allenamento per eliminarlo)_"]
    buttons = []
    for w in workouts:
        w_id = w.get("workoutId")
        name = w.get("workoutName", "Senza nome")
        sport = (w.get("sportType") or {}).get("sportTypeKey", "")
        icon = "🏋️" if sport == "strength_training" else ("🔥" if sport == "cardio_training" else "🏃")
        lines.append(f"• {icon} *{name}* (`{w_id}`)")
        short_name = name if len(name) <= 28 else name[:25] + "..."
        buttons.append([InlineKeyboardButton(f"🗑️ Elimina: {short_name}", callback_data=f"del_w:{w_id}")])

    await msg.edit_text(
        "\n".join(lines),
        parse_mode=ParseMode.MARKDOWN,
        reply_markup=InlineKeyboardMarkup(buttons),
    )


LAST_PROPOSAL_PATH = PROJECT_ROOT / "last_proposal.tmp.json"
LAST_SESSION_PATH = PROJECT_ROOT / "last_session.tmp.json"


def save_last_proposal(workout: Optional[WorkoutProposal]) -> None:
    try:
        if workout is None:
            if LAST_PROPOSAL_PATH.exists():
                LAST_PROPOSAL_PATH.unlink()
        else:
            LAST_PROPOSAL_PATH.write_text(workout.model_dump_json(indent=2), encoding="utf-8")
    except Exception as e:
        logger.warning(f"Impossibile salvare last_proposal.tmp.json: {e}")


def load_last_proposal() -> Optional[WorkoutProposal]:
    try:
        if LAST_PROPOSAL_PATH.exists():
            return WorkoutProposal.model_validate_json(LAST_PROPOSAL_PATH.read_text(encoding="utf-8"))
    except Exception as e:
        logger.warning(f"Impossibile caricare last_proposal.tmp.json: {e}")
    return None


def save_session_meta(raw_text: Optional[str] = None, detected_titles: Optional[list[str]] = None) -> None:
    import json
    try:
        if raw_text is None and detected_titles is None:
            if LAST_SESSION_PATH.exists():
                LAST_SESSION_PATH.unlink()
            return
        data = {}
        if LAST_SESSION_PATH.exists():
            try:
                data = json.loads(LAST_SESSION_PATH.read_text(encoding="utf-8"))
            except Exception:
                data = {}
        if raw_text is not None:
            data["last_raw_text"] = raw_text
        if detected_titles is not None:
            data["detected_titles"] = detected_titles
        LAST_SESSION_PATH.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
    except Exception as e:
        logger.warning(f"Impossibile salvare last_session.tmp.json: {e}")


def load_session_meta() -> dict[str, Any]:
    import json
    try:
        if LAST_SESSION_PATH.exists():
            return json.loads(LAST_SESSION_PATH.read_text(encoding="utf-8"))
    except Exception as e:
        logger.warning(f"Impossibile caricare last_session.tmp.json: {e}")
    return {}


async def safe_edit_text(target_message: Any, text: str, reply_markup: Optional[InlineKeyboardMarkup] = None) -> None:
    """Modifica un messaggio usando Markdown e, se ci sono caratteri speciali non bilanciati, riprova in testo semplice."""
    try:
        await target_message.edit_text(
            text,
            parse_mode=ParseMode.MARKDOWN,
            reply_markup=reply_markup,
        )
    except Exception:
        await target_message.edit_text(
            text,
            reply_markup=reply_markup,
        )


async def send_analysis_response(
    target_message: Any,
    result: AIAnalysisResult,
    context: ContextTypes.DEFAULT_TYPE,
) -> None:
    """Invia all'utente il risultato dell'analisi AI (selezione giorno, richiesta recupero o anteprima)."""
    if result.extracted_ocr_text:
        context.user_data["last_raw_text"] = result.extracted_ocr_text
        save_session_meta(raw_text=result.extracted_ocr_text)

    if result.workout is not None:
        context.user_data["current_workout"] = result.workout
        save_last_proposal(result.workout)

    if result.status == "needs_workout_selection" and result.detected_workout_titles:
        context.user_data["detected_titles"] = result.detected_workout_titles
        save_session_meta(detected_titles=result.detected_workout_titles)
        text = (
            f"🗂 *Ho trovato più allenamenti nella scheda:*\n\n"
            f"{result.assistant_message}\n\n"
            "👇 *Tocca il pulsante del giorno che vuoi preparare adesso* (oppure scrivilo in chat):"
        )
        await safe_edit_text(
            target_message,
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
        await safe_edit_text(target_message, text)
        return

    # Caso ready_for_preview
    if result.workout is None:
        await safe_edit_text(target_message, result.assistant_message)
        return

    preview_text = format_workout_preview(result.workout)
    full_text = (
        f"{preview_text}\n\n"
        f"💬 {result.assistant_message}\n\n"
        "👉 *Va bene così o vuoi modificare qualcosa?*\n"
        "• Premi **✅ Carica su Garmin** per inviarlo subito all'orologio.\n"
        "• Oppure **scrivimi qui sotto** cosa cambiare (es. _\"cambia il nome\"_, _\"metti 90s di pausa\"_, _\"aggiungi 10 kg\"_)."
    )
    await safe_edit_text(
        target_message,
        full_text,
        reply_markup=build_preview_keyboard(),
    )


async def _process_buffered_photos(chat_id: int, context: ContextTypes.DEFAULT_TYPE, trigger_message: Any) -> None:
    """Attende 1.5 secondi per raccogliere tutti gli screenshot di un invio multiplo e li analizza insieme."""
    await asyncio.sleep(1.5)
    photos: list[bytes] = context.user_data.pop("photo_buffer", [])
    caption: str = context.user_data.pop("photo_caption_buffer", "")
    context.user_data.pop("photo_timer_task", None)

    if not photos:
        return

    context.user_data["last_images_list"] = photos
    context.user_data["last_raw_text"] = caption
    context.user_data.pop("current_workout", None)
    save_last_proposal(None)
    save_session_meta(raw_text=caption, detected_titles=[])

    count_str = f"{len(photos)} immagini" if len(photos) > 1 else "l'immagine"
    wait_msg = await trigger_message.reply_text(f"🤖 Analizzo {count_str} con Gemini e preparo l'allenamento Garmin...")

    try:
        parser = GarminAIParser()
        result = await asyncio.to_thread(
            parser.analyze_input,
            user_text=caption if caption else None,
            images_list=photos,
        )
        await send_analysis_response(wait_msg, result, context)
    except Exception as e:
        logger.exception("Errore durante l'analisi AI delle foto")
        await safe_edit_text(wait_msg, f"❌ Errore durante l'analisi: `{e}`")


async def handle_photo_or_text(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return

    message = update.message
    if not message:
        return

    user_text = (message.text or message.caption or "").strip()

    if message.photo:
        photo_file = await message.photo[-1].get_file()
        byte_array = await photo_file.download_as_bytearray()
        buf: list[bytes] = context.user_data.setdefault("photo_buffer", [])
        buf.append(bytes(byte_array))
        if user_text:
            context.user_data["photo_caption_buffer"] = user_text

        old_task: Optional[asyncio.Task] = context.user_data.get("photo_timer_task")
        if old_task and not old_task.done():
            old_task.cancel()

        context.user_data["photo_timer_task"] = asyncio.create_task(
            _process_buffered_photos(message.chat_id, context, message)
        )
        return

    if not context.user_data.get("current_workout") and not context.user_data.get("detected_titles"):
        persisted = load_last_proposal()
        meta = load_session_meta()
        if persisted is not None:
            context.user_data["current_workout"] = persisted
        elif meta.get("last_raw_text") and len(user_text.split()) <= 15:
            # L'utente sta probabilmente rispondendo a una domanda (es. selezione giorno o recupero) dopo un riavvio
            context.user_data["last_raw_text"] = meta["last_raw_text"]
            context.user_data["detected_titles"] = meta.get("detected_titles", [])
        else:
            context.user_data["last_raw_text"] = user_text
            context.user_data.pop("last_images_list", None)
            save_session_meta(raw_text=user_text, detected_titles=[])

    wait_msg = await message.reply_text("🤖 Analizzo con Gemini e preparo l'allenamento Garmin...")

    try:
        parser = GarminAIParser()
        current_workout: Optional[WorkoutProposal] = context.user_data.get("current_workout")
        conv_context = context.user_data.get("last_raw_text")
        # Passiamo le immagini grezze solo se non abbiamo già né una bozza né il testo OCR salvato
        images_list: Optional[list[bytes]] = None
        if current_workout is None and not conv_context and context.user_data.get("last_images_list"):
            images_list = context.user_data.get("last_images_list")

        result = await asyncio.to_thread(
            parser.analyze_input,
            user_text=user_text,
            images_list=images_list,
            current_workout=current_workout,
            conversation_context=conv_context if current_workout is None else None,
        )
        await send_analysis_response(wait_msg, result, context)
    except Exception as e:
        logger.exception("Errore durante l'analisi AI")
        await safe_edit_text(wait_msg, f"❌ Errore durante l'analisi: `{e}`")


async def handle_callback(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return

    query = update.callback_query
    if not query:
        return
    try:
        await query.answer()
    except Exception:
        pass
    data = query.data or ""

    if data == "action:cancel":
        context.user_data.clear()
        save_last_proposal(None)
        save_session_meta(None, None)
        await query.edit_message_text("🗑️ Operazione annullata. Mandami pure una nuova scheda quando vuoi!")
        return

    if data.startswith("del_w:"):
        w_id = data.split(":", 1)[1]
        mgr = GarminWorkoutManager()
        try:
            await asyncio.to_thread(mgr.delete_workout, w_id)
            await query.edit_message_text(
                f"🗑️ Allenamento ID `{w_id}` eliminato con successo dal tuo Garmin Connect!\nUsa `/lista` per vedere l'elenco aggiornato.",
                parse_mode=ParseMode.MARKDOWN,
            )
        except Exception as e:
            await query.edit_message_text(f"❌ Errore durante l'eliminazione: {e}")
        return

    if data.startswith("select_day:"):
        idx = int(data.split(":", 1)[1])
        meta = load_session_meta()
        titles: list[str] = context.user_data.get("detected_titles") or meta.get("detected_titles", [])
        chosen_title = titles[idx] if 0 <= idx < len(titles) else f"Giorno {idx + 1}"
        await safe_edit_text(query.message, f"⏳ Estraggo l'allenamento *{chosen_title}*...")

        try:
            parser = GarminAIParser()
            raw_text = context.user_data.get("last_raw_text") or meta.get("last_raw_text")
            images_list = context.user_data.get("last_images_list") if not raw_text else None
            result = await asyncio.to_thread(
                parser.analyze_input,
                user_text=f"Estrai SOLO l'allenamento '{chosen_title}' dalla scheda precedente.",
                images_list=images_list,
                conversation_context=raw_text,
            )
            await send_analysis_response(query.message, result, context)
        except Exception as e:
            logger.exception("Errore durante l'estrazione del giorno selezionato")
            await safe_edit_text(query.message, f"❌ Errore: `{e}`")
        return

    if data in ("action:upload", "action:upload_replace", "action:upload_new"):
        proposal: Optional[WorkoutProposal] = context.user_data.get("current_workout") or load_last_proposal()
        if not proposal:
            await query.edit_message_text("⚠️ Nessun allenamento in memoria da caricare. Rimandami la scheda!")
            return
        context.user_data["current_workout"] = proposal

        mgr = GarminWorkoutManager()

        if data == "action:upload":
            try:
                existing = await asyncio.to_thread(mgr.find_workouts_by_name, proposal.workout_name)
            except Exception as e:
                await query.edit_message_text(f"❌ Errore di connessione a Garmin Connect: {e}")
                return

            if existing:
                old_ids = ", ".join(str(w.get("workoutId")) for w in existing)
                await safe_edit_text(
                    query.message,
                    f"⚠️ *Attenzione:* Sul tuo Garmin Connect esiste già un allenamento chiamato:\n"
                    f"`{proposal.workout_name}` (ID: `{old_ids}`).\n\n"
                    "Come preferisci procedere?",
                    reply_markup=build_duplicate_keyboard(),
                )
                return

        replace = data == "action:upload_replace"
        await safe_edit_text(
            query.message,
            f"🚀 Caricamento di *{proposal.workout_name}* su Garmin Connect in corso...",
        )
        try:
            res = await asyncio.to_thread(mgr.upload_proposal, proposal, replace)
            replaced_note = (
                f"\n🔄 _Sostituito il vecchio allenamento (ID: {', '.join(map(str, res['deletedIds']))})._"
                if res["deletedIds"]
                else ""
            )
            await safe_edit_text(
                query.message,
                f"🎉 *Allenamento caricato con successo su Garmin Connect!*\n\n"
                f"🏷 *Nome:* `{res['workoutName']}`\n"
                f"🆔 *ID Garmin:* `{res['workoutId']}`"
                f"{replaced_note}\n\n"
                "📱 _Apri l'app Garmin Connect e sincronizza l'orologio per trovarlo pronto!_",
            )
            context.user_data.pop("current_workout", None)
            save_last_proposal(None)
            save_session_meta(None, None)
        except Exception as e:
            logger.exception("Errore durante l'upload su Garmin Connect")
            await safe_edit_text(query.message, f"❌ Errore durante il caricamento su Garmin: `{e}`")


async def error_handler(update: object, context: ContextTypes.DEFAULT_TYPE) -> None:
    logger.error("Eccezione catturata dal bot:", exc_info=context.error)


def _kill_stale_instances() -> None:
    """Termina eventuali vecchie istanze rimaste appese in background per evitare 409 Conflict su Telegram."""
    import signal
    import subprocess
    my_pid = os.getpid()
    try:
        out = subprocess.check_output(["pgrep", "-f", "telegram_bot/bot.py"], text=True)
        for line in out.splitlines():
            line = line.strip()
            if line.isdigit():
                pid = int(line)
                if pid != my_pid:
                    try:
                        os.kill(pid, signal.SIGTERM)
                        logger.info(f"Terminata vecchia istanza bot in background (PID {pid})")
                    except Exception:
                        pass
    except Exception:
        pass


def main() -> None:
    _kill_stale_instances()
    load_dotenv(ENV_PATH, override=True)
    bot_token = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
    gemini_key = os.environ.get("GEMINI_API_KEY", "").strip()

    if not bot_token or not gemini_key or "INSERISCI_QUI" in bot_token or "INSERISCI_QUI" in gemini_key:
        print("=" * 65)
        print("⚠️  CONFIGURAZIONE MANCANTE NEL FILE .env")
        print("=" * 65)
        print(f"Controlla il file: {ENV_PATH}")
        print("Assicurati che TELEGRAM_BOT_TOKEN e GEMINI_API_KEY siano inseriti.")
        sys.exit(1)

    print("=" * 65)
    print("🚀 GARMIN AI WORKOUT BOT AVVIATO E IN ASCOLTO!")
    print("=" * 65)
    allowed = get_allowed_user_id()
    if allowed:
        print(f"🔒 Privacy attiva: risponde solo al tuo ID Telegram ({allowed})")
    else:
        print("🔒 Privacy attiva: il primo utente che scriverà verrà registrato come unico proprietario.")
    print("📱 Apri il bot su Telegram dallo smartphone e invia una foto o un testo!")
    print("🛑 Per spegnere il bot quando hai finito, premi Ctrl+C o chiudi questa finestra.")
    print("=" * 65)

    app = Application.builder().token(bot_token).build()
    app.add_handler(CommandHandler("start", cmd_start))
    app.add_handler(CommandHandler("help", cmd_start))
    app.add_handler(CommandHandler("annulla", cmd_cancel))
    app.add_handler(CommandHandler("lista", cmd_lista))
    app.add_handler(CallbackQueryHandler(handle_callback))
    app.add_handler(MessageHandler(filters.PHOTO | (filters.TEXT & ~filters.COMMAND), handle_photo_or_text))
    app.add_error_handler(error_handler)

    app.run_polling(drop_pending_updates=False)


if __name__ == "__main__":
    main()
