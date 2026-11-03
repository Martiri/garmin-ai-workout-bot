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


def build_preview_keyboard(
    has_queue: bool = False,
    queue_remaining: int = 0,
    coach_seduta: Optional[str] = None,
) -> InlineKeyboardMarkup:
    upload_text = f"✅ Carica su Garmin ({queue_remaining} rimanenti)" if has_queue and queue_remaining > 0 else "✅ Carica su Garmin"
    buttons = [
        [
            InlineKeyboardButton(upload_text, callback_data="action:upload"),
            InlineKeyboardButton("🔄 Sostituisci vecchio", callback_data="action:upload_replace"),
        ]
    ]
    if coach_seduta in ("A", "B", "C"):
        buttons.append([
            InlineKeyboardButton(f"📅 Cambia Settimana W1–W8 (Seduta {coach_seduta})", callback_data=f"coach_menu:{coach_seduta}"),
        ])
    elif coach_seduta == "VOLPE":
        buttons.append([
            InlineKeyboardButton("🏃 W1 (4x400)", callback_data="coach_w:VOLPE:1"),
            InlineKeyboardButton("🏃 W2 (3x600)", callback_data="coach_w:VOLPE:2"),
            InlineKeyboardButton("🏃 W3 (4x400)", callback_data="coach_w:VOLPE:3"),
        ])
        buttons.append([
            InlineKeyboardButton("🏃 W4 (5x400)", callback_data="coach_w:VOLPE:4"),
            InlineKeyboardButton("🏃 W5 (4x400)", callback_data="coach_w:VOLPE:5"),
            InlineKeyboardButton("🛷 W6 (Traino 30%)", callback_data="coach_w:VOLPE:6"),
        ])
        buttons.append([
            InlineKeyboardButton("🏃 W7 (4x400)", callback_data="coach_w:VOLPE:7"),
            InlineKeyboardButton("🛷 W8 (Traino 35%)", callback_data="coach_w:VOLPE:8"),
            InlineKeyboardButton("🏃 W9 (4x400)", callback_data="coach_w:VOLPE:9"),
        ])
    buttons.append([
        InlineKeyboardButton("➕ +1 Serie a tutti", callback_data="qmod:sets_plus"),
        InlineKeyboardButton("➖ -1 Serie a tutti", callback_data="qmod:sets_minus"),
    ])
    buttons.append([
        InlineKeyboardButton("⏱️ Recupero 60s", callback_data="qmod:rest_60"),
        InlineKeyboardButton("⏱️ Recupero 90s", callback_data="qmod:rest_90"),
    ])
    if has_queue and queue_remaining > 0:
        buttons.append([
            InlineKeyboardButton("⏭️ Salta questo giorno e vai al prossimo", callback_data="queue:skip"),
        ])
    buttons.append([
        InlineKeyboardButton("📋 Torna alla Lista", callback_data="list:open"),
        InlineKeyboardButton("🗑️ Annulla", callback_data="action:cancel"),
    ])
    return InlineKeyboardMarkup(buttons)


def build_coach_week_keyboard_ptb(seduta: str) -> InlineKeyboardMarkup:
    s = seduta.upper()
    rows: list[list[InlineKeyboardButton]] = []
    if s == "VOLPE":
        for w in range(1, 9, 2):
            w1_info = VOLPE_WEEK_CONFIG[w]
            w2_info = VOLPE_WEEK_CONFIG[w + 1]
            rows.append([
                InlineKeyboardButton(f"📅 {w1_info['short']}", callback_data=f"coach_w:VOLPE:{w}"),
                InlineKeyboardButton(f"📅 {w2_info['short']}", callback_data=f"coach_w:VOLPE:{w+1}"),
            ])
        w9_info = VOLPE_WEEK_CONFIG[9]
        rows.append([
            InlineKeyboardButton(f"📅 {w9_info['short']}", callback_data="coach_w:VOLPE:9"),
        ])
    else:
        for w in range(1, 9, 2):
            w1_info = WEEK_CONFIG[w]
            w2_info = WEEK_CONFIG[w + 1]
            rows.append([
                InlineKeyboardButton(f"📅 {w1_info['short']}", callback_data=f"coach_w:{s}:{w}"),
                InlineKeyboardButton(f"📅 {w2_info['short']}", callback_data=f"coach_w:{s}:{w+1}"),
            ])
    rows.append([
        InlineKeyboardButton("📋 Torna alla Lista Garmin", callback_data="list:open"),
        InlineKeyboardButton("❌ Chiudi", callback_data="list:close"),
    ])
    return InlineKeyboardMarkup(rows)


def build_coach_program_main_keyboard_ptb() -> InlineKeyboardMarkup:
    return InlineKeyboardMarkup([
        [
            InlineKeyboardButton("🚀 Palestra: Aggiorna TUTTE E 3 (Lun A + Mer B + Ven C)", callback_data="coach_menu:ALL"),
        ],
        [
            InlineKeyboardButton("🏃🛷 Corsa e traino Volpe (W1–W9)", callback_data="coach_menu:VOLPE"),
        ],
        [
            InlineKeyboardButton("🏋️ Lunedì - Seduta A", callback_data="coach_menu:A"),
            InlineKeyboardButton("🏋️ Mercoledì - Seduta B", callback_data="coach_menu:B"),
        ],
        [
            InlineKeyboardButton("🏋️ Venerdì - Seduta C", callback_data="coach_menu:C"),
            InlineKeyboardButton("📋 Lista Garmin", callback_data="list:open"),
        ],
        [
            InlineKeyboardButton("❌ Chiudi", callback_data="list:close"),
        ],
    ])


def build_album_choice_keyboard() -> InlineKeyboardMarkup:
    return InlineKeyboardMarkup([
        [
            InlineKeyboardButton("🏋️ Allenamento Unico (unisci le foto)", callback_data="album:single"),
        ],
        [
            InlineKeyboardButton("📑 Più Allenamenti Separati (giorni diversi)", callback_data="album:multi"),
        ],
        [
            InlineKeyboardButton("🗑️ Annulla", callback_data="action:cancel"),
        ],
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
        "• `/lista` — Vedi, **modifica (✏️)** o elimina gli allenamenti salvati sul tuo Garmin\n"
        "• `/programma` o `/settimana` — Cambia settimana (`W1–W8`) alle Sedute A, B, C del preparatore senza inviare foto\n"
        "• `/pesi` — Visualizza e sincronizza i carichi registrati dagli allenamenti svolti sull'orologio\n"
        "• `/annulla` — Azzera l'allenamento in corso di creazione"
    )
    await update.message.reply_text(text, parse_mode=ParseMode.MARKDOWN)


def dict_to_ptb_markup(markup_dict: dict[str, Any]) -> InlineKeyboardMarkup:
    """Converte una struttura inline_keyboard dict in InlineKeyboardMarkup di python-telegram-bot."""
    rows: list[list[InlineKeyboardButton]] = []
    for r in markup_dict.get("inline_keyboard", []):
        rows.append([InlineKeyboardButton(b["text"], callback_data=b["callback_data"]) for b in r])
    return InlineKeyboardMarkup(rows)


async def cmd_pesi(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    text_body, markup_dict = format_weights_bot_message()
    await update.message.reply_text(
        text_body,
        parse_mode=ParseMode.MARKDOWN,
        reply_markup=dict_to_ptb_markup(markup_dict),
    )


async def cmd_cancel(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    context.user_data.clear()
    save_last_proposal(None)
    await update.message.reply_text("🗑️ Sessione azzerata. Mandami pure una nuova foto o testo quando vuoi!")


async def cmd_programma(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    await update.message.reply_text(
        "📅 *Programma Preparatore Atletico (8 Settimane: W1–W8)*\n\n"
        "Scegli se aggiornare **tutte e 3 le sedute insieme** (Lunedì A, Mercoledì B, Venerdì C) "
        "oppure selezionare una singola seduta da configurare:",
        reply_markup=build_coach_program_main_keyboard_ptb(),
        parse_mode=ParseMode.MARKDOWN,
    )


def format_workout_list_message_ptb(
    workouts: list[dict[str, Any]], deleted_note: str = ""
) -> tuple[str, InlineKeyboardMarkup]:
    lines = [
        "📋 *Allenamenti salvati su Garmin Connect:*",
        "_(Tocca ✏️ *Modifica* per cambiare settimana W1–W8 o modificare serie/recuperi senza mandare foto, oppure 🗑️ per eliminare)_",
    ]
    if deleted_note:
        lines.append(f"\n{deleted_note}\n")
    else:
        lines.append("")

    buttons: list[list[InlineKeyboardButton]] = [
        [InlineKeyboardButton("📅 Scheda Preparatore (Cambia Settimana W1–W8)", callback_data="coach_prog:main")]
    ]
    for w in workouts:
        w_id = w.get("workoutId")
        name = w.get("workoutName", "Senza nome")
        sport = (w.get("sportType") or {}).get("sportTypeKey", "")
        icon = "🏋️" if sport == "strength_training" else ("🔥" if sport == "cardio_training" else "🏃")
        lines.append(f"• {icon} *{name}* (`{w_id}`)")
        short_name = name if len(name) <= 18 else name[:16] + ".."
        buttons.append([
            InlineKeyboardButton(f"✏️ Modifica: {short_name}", callback_data=f"edit_w:{w_id}"),
            InlineKeyboardButton("🗑️ Elimina", callback_data=f"del_w:{w_id}"),
        ])

    buttons.append([
        InlineKeyboardButton("⚖️ Gestione Pesi & Carichi", callback_data="weights:open"),
        InlineKeyboardButton("❌ Chiudi lista", callback_data="list:close"),
    ])
    return "\n".join(lines), InlineKeyboardMarkup(buttons)


async def cmd_lista(update: Update, context: ContextTypes.DEFAULT_TYPE) -> None:
    if not await check_auth(update):
        return
    msg = await update.message.reply_text("🔄 Lettura degli allenamenti dal tuo account Garmin Connect...")
    mgr = GarminWorkoutManager()
    try:
        workouts = await asyncio.to_thread(mgr.list_workouts, 15)
    except Exception as e:
        await msg.edit_text(f"❌ Errore di connessione a Garmin Connect: {e}")
        return

    if not workouts:
        await msg.edit_text("📭 Non ci sono allenamenti salvati sul tuo Garmin Connect.")
        return

    text_body, keyboard = format_workout_list_message_ptb(workouts)
    await safe_edit_text(msg, text_body, reply_markup=keyboard)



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


def save_session_meta(
    raw_text: Optional[str] = None,
    detected_titles: Optional[list[str]] = None,
    workout_queue: Optional[list[str]] = None,
    queue_index: Optional[int] = None,
    preview_message_id: Optional[int] = None,
) -> None:
    import json
    try:
        if raw_text is None and detected_titles is None and workout_queue is None and queue_index is None and preview_message_id is None:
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
        if workout_queue is not None:
            data["workout_queue"] = workout_queue
        if queue_index is not None:
            data["queue_index"] = queue_index
        if preview_message_id is not None:
            data["preview_message_id"] = preview_message_id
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


async def safe_delete_message(context: ContextTypes.DEFAULT_TYPE, chat_id: int, message_id: int) -> None:
    """Cancella un messaggio da Telegram in modo sicuro."""
    if not message_id:
        return
    try:
        await context.bot.delete_message(chat_id=chat_id, message_id=message_id)
    except Exception as e:
        logger.debug(f"Impossibile eliminare messaggio {message_id}: {e}")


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

    meta = load_session_meta()
    queue = context.user_data.get("workout_queue") or meta.get("workout_queue", [])
    q_idx = context.user_data.get("queue_index") if context.user_data.get("queue_index") is not None else meta.get("queue_index", 0)
    has_queue = len(queue) > 1 and q_idx < len(queue)
    queue_remaining = len(queue) - 1 - q_idx if has_queue else 0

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
    queue_banner = ""
    if has_queue:
        queue_banner = f"📍 *Allenamento {q_idx + 1} di {len(queue)}* (`{queue[q_idx]}`)\n\n"

    coach_detected = detect_coach_seduta_from_name(result.workout.workout_name)
    coach_seduta = coach_detected[0] if coach_detected else None

    full_text = (
        f"{queue_banner}"
        f"{preview_text}\n\n"
        f"💬 {result.assistant_message}\n\n"
        "👉 *Va bene così o vuoi modificare qualcosa?*\n"
        "• Premi **✅ Carica su Garmin** (o **🔄 Sostituisci vecchio**) per inviarlo subito all'orologio.\n"
        "• Usa i **bottoni rapidi qui sotto** (es. cambio settimana `W1–W8`, `+1/-1 Serie`, `Recupero`) oppure **scrivimi qui sotto** qualsiasi modifica a parole tue!"
    )
    await safe_edit_text(
        target_message,
        full_text,
        reply_markup=build_preview_keyboard(
            has_queue=has_queue,
            queue_remaining=queue_remaining,
            coach_seduta=coach_seduta,
        ),
    )
    prev_id = getattr(target_message, "message_id", None)
    if prev_id:
        context.user_data["preview_message_id"] = prev_id
        save_session_meta(preview_message_id=prev_id)


async def proceed_next_queued_workout(
    context: ContextTypes.DEFAULT_TYPE,
    chat_id: int,
    trigger_message: Any,
) -> None:
    """Passa al prossimo allenamento nella coda sequenziale."""
    meta = load_session_meta()
    queue: list[str] = context.user_data.get("workout_queue") or meta.get("workout_queue", [])
    q_idx: int = (context.user_data.get("queue_index") if context.user_data.get("queue_index") is not None else meta.get("queue_index", 0)) + 1
    raw_text: str = context.user_data.get("last_raw_text") or meta.get("last_raw_text", "")

    if q_idx >= len(queue):
        context.user_data["workout_queue"] = []
        context.user_data["queue_index"] = 0
        save_session_meta(workout_queue=[], queue_index=0)
        await trigger_message.reply_text("🏁 *Tutti gli allenamenti della scheda sono stati completati e gestiti!* Ottimo lavoro!", parse_mode=ParseMode.MARKDOWN)
        return

    context.user_data["queue_index"] = q_idx
    save_session_meta(queue_index=q_idx)
    next_title = queue[q_idx]
    wait_msg = await trigger_message.reply_text(
        f"⏳ Preparo l'allenamento *{q_idx + 1} di {len(queue)}*: `{next_title}`...",
        parse_mode=ParseMode.MARKDOWN,
    )

    try:
        parser = GarminAIParser()
        result = await asyncio.to_thread(
            parser.analyze_input,
            user_text=f"Estrai SOLO l'allenamento '{next_title}' dalla scheda precedente.",
            conversation_context=raw_text if raw_text else None,
            force_single_workout=True,
        )
        await send_analysis_response(wait_msg, result, context)
    except Exception as e:
        logger.exception("Errore caricamento prossimo allenamento in coda")
        await safe_edit_text(wait_msg, f"❌ Errore durante l'estrazione di `{next_title}`: `{e}`")


async def _process_buffered_photos(chat_id: int, context: ContextTypes.DEFAULT_TYPE, trigger_message: Any) -> None:
    """Attende 1.5 secondi per raccogliere gli screenshot e mostra sempre il Cestino Foto."""
    await asyncio.sleep(1.5)
    photos: list[bytes] = context.user_data.pop("photo_buffer", [])
    caption: str = context.user_data.pop("photo_caption_buffer", "")
    context.user_data.pop("photo_timer_task", None)

    if not photos:
        return

    existing_photos: list[bytes] = context.user_data.get("last_images_list", [])
    existing_photos.extend(photos)
    context.user_data["last_images_list"] = existing_photos
    if caption or not context.user_data.get("last_raw_text"):
        context.user_data["last_raw_text"] = caption

    count = len(existing_photos)
    count_str = "1 foto ricevuta" if count == 1 else f"{count} foto ricevute"
    await trigger_message.reply_text(
        f"📸 *{count_str} nel cestino!*\n"
        "_(Puoi inviarne altre oppure cliccare qui sotto per avviare l'analisi)_\n\n"
        "Come preferisci elaborarle?",
        reply_markup=build_album_choice_keyboard(),
        parse_mode=ParseMode.MARKDOWN,
    )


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

    current_workout: Optional[WorkoutProposal] = context.user_data.get("current_workout")
    # Se l'utente sta modificando un allenamento esistente, cancelliamo la vecchia anteprima dalla chat!
    meta = load_session_meta()
    old_preview_id = context.user_data.get("preview_message_id") or meta.get("preview_message_id")
    if current_workout is not None and old_preview_id:
        await safe_delete_message(context, message.chat_id, old_preview_id)
        context.user_data["preview_message_id"] = None
        save_session_meta(preview_message_id=0)

    wait_prompt = "🤖 Applico le modifiche richieste all'allenamento..." if current_workout else "🤖 Analizzo con Gemini e preparo l'allenamento Garmin..."
    wait_msg = await message.reply_text(wait_prompt)

    try:
        parser = GarminAIParser()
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
    data = query.data or ""
    if not data.startswith("del_w:") and data != "list:close":
        try:
            await query.answer()
        except Exception:
            pass

    if data == "action:cancel":
        context.user_data.clear()
        save_last_proposal(None)
        save_session_meta(None, None, [], 0)
        await query.edit_message_text("🗑️ Operazione annullata. Mandami pure una nuova scheda quando vuoi!")
        return

    if data == "queue:skip":
        await safe_edit_text(query.message, "⏭️ Allenamento saltato.")
        await proceed_next_queued_workout(context, query.message.chat_id, query.message)
        return

    if data == "list:open":
        await safe_edit_text(query.message, "🔄 Lettura degli allenamenti dal tuo account Garmin Connect...")
        mgr = GarminWorkoutManager()
        try:
            workouts = await asyncio.to_thread(mgr.list_workouts, 15)
            if not workouts:
                await safe_edit_text(query.message, "📭 Non ci sono allenamenti salvati sul tuo Garmin Connect.")
                return
            text_body, keyboard = format_workout_list_message_ptb(workouts)
            await safe_edit_text(query.message, text_body, reply_markup=keyboard)
        except Exception as e:
            await safe_edit_text(query.message, f"❌ Errore recupero lista Garmin: `{e}`")
        return

    if data == "weights:open":
        text_body, markup_dict = format_weights_bot_message()
        await safe_edit_text(query.message, text_body, reply_markup=dict_to_ptb_markup(markup_dict))
        return

    if data == "sync_w:now":
        await safe_edit_text(query.message, "🔄 Scansione attività recenti su Garmin Connect ed estrazione carichi...")
        mgr = GarminWorkoutManager()
        try:
            results = await asyncio.to_thread(scan_and_sync_recent_activities, mgr, 15, None, False)
            text_body, markup_dict = format_weights_bot_message()
            note = (
                f"✅ *Sincronizzazione completata!* (Trovate {len(results)} sedute)\n\n"
                if results
                else "ℹ️ *Nessun nuovo carico rispetto all'ultima sincronizzazione.*\n\n"
            )
            await safe_edit_text(query.message, note + text_body, reply_markup=dict_to_ptb_markup(markup_dict))
        except Exception as e:
            logger.exception("Errore sync_w:now in bot.py")
            await safe_edit_text(query.message, f"❌ Errore durante la sincronizzazione pesi: `{e}`")
        return

    if data.startswith("apply_w:"):
        parts = data.split(":")
        sed = parts[1].upper()
        w_arg = int(parts[2]) if len(parts) > 2 and parts[2].isdigit() else 0
        await safe_edit_text(query.message, f"⏳ Applico i pesi registrati alla *Seduta {sed}* su Garmin Connect...")
        mgr = GarminWorkoutManager()
        try:
            res = await asyncio.to_thread(apply_weights_to_garmin, mgr, sed, (w_arg if w_arg > 0 else None))
            w_name = res.get("workout_name", f"Seduta {sed}")
            keyboard = InlineKeyboardMarkup([
                [InlineKeyboardButton("⚖️ Gestione Pesi & Carichi", callback_data="weights:open")],
                [InlineKeyboardButton("📋 Torna alla Lista", callback_data="list:open")],
                [InlineKeyboardButton("❌ Chiudi", callback_data="list:close")],
            ])
            await safe_edit_text(
                query.message,
                f"🎉 *Carichi applicati con successo!*\n\n"
                f"🏋️ *{w_name}* è stato aggiornato su Garmin Connect con i tuoi carichi registrati sull'orologio.\n\n"
                f"⌚ _Sincronizza l'orologio tramite l'app Garmin Connect per trovare i pesi pronti alla prossima esecuzione!_",
                reply_markup=keyboard,
            )
        except Exception as e:
            logger.exception("Errore apply_w in bot.py")
            await safe_edit_text(query.message, f"❌ Errore durante l'aggiornamento dell'allenamento su Garmin:\n`{e}`")
        return

    if data.startswith("ignore_w:"):
        await safe_edit_text(
            query.message,
            "👌 *Notifica ignorata.*\n\n"
            "I carichi restano salvati nel database. Puoi visualizzarli o applicarli in qualsiasi momento digitando /pesi.",
        )
        return

    if data == "coach_prog:main":
        await safe_edit_text(
            query.message,
            "📅 *Programma Preparatore Atletico (8 Settimane: W1–W8)*\n\n"
            "Scegli se aggiornare **tutte e 3 le sedute insieme** (Lunedì A, Mercoledì B, Venerdì C) "
            "oppure selezionare una singola seduta da configurare:",
            reply_markup=build_coach_program_main_keyboard_ptb(),
        )
        return

    if data.startswith("coach_menu:"):
        sed = data.split(":", 1)[1].upper()
        if sed == "VOLPE":
            await safe_edit_text(
                query.message,
                "🏃🛷 *Corsa e traino Volpe (9 Settimane W1–W9):*\n\n"
                "• **W1, W3, W5, W7, W9 (Scarico)**: `4×400m` @RPE 3–4 (rec 90\" + Lap)\n"
                "• **W2 (Carico)**: `3×600m` in progressione @RPE 4→6 (rec 2'00\" + Lap)\n"
                "• **W4 (Carico Volume)**: `5×400m` @RPE 4–6 (rec 1'45\" + Lap)\n"
                "• **W6 (Carico Traino 30% PC)**: `4×15m Slitta (+22.5 kg)` — rec 3'30\" + Lap\n"
                "• **W8 (Carico Traino 35% PC)**: `4×15m Slitta (+26.5 kg)` — rec 3'30\" + Lap",
                reply_markup=build_coach_week_keyboard_ptb("VOLPE"),
            )
            return

        target_label = (
            "TUTTE E 3 LE SEDUTE (Lunedì A + Mercoledì B + Venerdì C)"
            if sed == "ALL"
            else f"Seduta {sed}"
        )
        await safe_edit_text(
            query.message,
            f"📅 *Seleziona la Settimana (W1–W8) per {target_label}:*\n\n"
            "• **W1, W3, W5, W7**: Settimane di *Carico*\n"
            "• **W2, W4, W8**: Settimane di *Scarico* (+mobilità dolce e core)\n"
            "• **W6**: Settimana *Intermedia* (consolidamento)",
            reply_markup=build_coach_week_keyboard_ptb(sed),
        )
        return

    if data.startswith("coach_w:"):
        parts = data.split(":")
        sed = parts[1].upper()
        w_num = int(parts[2])

        if sed == "VOLPE":
            v_info = VOLPE_WEEK_CONFIG.get(w_num, VOLPE_WEEK_CONFIG[1])
            prop = build_volpe_running_workout(w_num)
            context.user_data["current_workout"] = prop
            save_last_proposal(prop)
            ai_res = AIAnalysisResult(
                status="ready_for_preview",
                detected_workout_titles=[],
                extracted_ocr_text="",
                assistant_message=(
                    f"✅ Ho preparato *{prop.workout_name}* ({v_info['label']}: `{v_info['dose_str']}`). "
                    "Premi **🔄 Sostituisci vecchio** per aggiornare direttamente la seduta su Garmin Connect!"
                ),
                workout=prop,
            )
            await send_analysis_response(query.message, ai_res, context)
            return

        w_info = WEEK_CONFIG.get(w_num, WEEK_CONFIG[1])

        if sed == "ALL":
            await safe_edit_text(
                query.message,
                f"🚀 *Aggiornamento automatico di Lunedì (A), Mercoledì (B) e Venerdì (C) alla {w_info['label']}* in corso su Garmin Connect...",
            )
            mgr = GarminWorkoutManager()
            uploaded_summary: list[str] = []
            try:
                for s_letter in ("A", "B", "C"):
                    prop = build_coach_workout(s_letter, w_num)
                    res = await asyncio.to_thread(mgr.upload_proposal, prop, True)
                    rep_str = " _(sostituito vecchio ID)_" if res.get("deletedIds") else ""
                    uploaded_summary.append(f"✅ *{res.get('workoutName')}* (`{res.get('workoutId')}`){rep_str}")
                await safe_edit_text(
                    query.message,
                    f"🎉 *Tutte e 3 le sedute sono state aggiornate alla Settimana W{w_num} ({w_info['type']})!*\n\n"
                    + "\n".join(uploaded_summary)
                    + "\n\n📱 _Sincronizza l'app Garmin Connect per trovarle pronte sull'orologio!_",
                    reply_markup=InlineKeyboardMarkup([[InlineKeyboardButton("📋 Vai alla Lista Garmin", callback_data="list:open")]]),
                )
            except Exception as e:
                logger.exception("Errore aggiornamento multiplo coach_w:ALL")
                await safe_edit_text(query.message, f"❌ Errore durante il caricamento su Garmin: `{e}`")
            return

        prop = build_coach_workout(sed, w_num)
        context.user_data["current_workout"] = prop
        save_last_proposal(prop)
        ai_res = AIAnalysisResult(
            status="ready_for_preview",
            detected_workout_titles=[],
            extracted_ocr_text="",
            assistant_message=(
                f"Ho preparato *{prop.workout_name}* secondo la tabella del preparatore ({w_info['label']}: `{w_info['dose_str']}`). "
                "Premi **🔄 Sostituisci vecchio** per aggiornare direttamente la seduta su Garmin Connect!"
            ),
            workout=prop,
        )
        await send_analysis_response(query.message, ai_res, context)
        return

    if data.startswith("edit_w:"):
        w_id = data.split(":", 1)[1]
        await safe_edit_text(query.message, f"🔄 Carico l'allenamento `{w_id}` da Garmin Connect per modificarlo...")
        mgr = GarminWorkoutManager()
        try:
            detail = await asyncio.to_thread(mgr.get_workout_detail, w_id)
            proposal = garmin_json_to_proposal(detail)
            context.user_data["current_workout"] = proposal
            save_last_proposal(proposal)
            coach_det = detect_coach_seduta_from_name(proposal.workout_name)
            coach_sed = coach_det[0] if coach_det else None
            hint = (
                f"È la *Seduta {coach_sed}* del preparatore! Puoi toccare **📅 Cambia Settimana W1–W8** qui sotto per passare subito a un'altra settimana, "
                "usare i tasti rapidi (`+1/-1 Serie`, `Recupero`) o scrivermi in chat qualsiasi modifica."
                if coach_sed
                else "Usa i bottoni rapidi qui sotto (`+1/-1 Serie`, `Recupero 60s/90s`) oppure scrivimi in chat cosa vuoi cambiare!"
            )
            ai_res = AIAnalysisResult(
                status="ready_for_preview",
                detected_workout_titles=[],
                extracted_ocr_text="",
                assistant_message=hint,
                workout=proposal,
            )
            await send_analysis_response(query.message, ai_res, context)
        except Exception as e:
            logger.exception(f"Errore caricamento workout {w_id} per modifica")
            await safe_edit_text(query.message, f"❌ Impossibile caricare l'allenamento `{w_id}`: `{e}`")
        return

    if data.startswith("qmod:"):
        mod_cmd = data.split(":", 1)[1]
        proposal = context.user_data.get("current_workout") or load_last_proposal()
        if not proposal:
            await safe_edit_text(query.message, "⚠️ Nessun allenamento attivo da modificare. Apri `/lista` e tocca *✏️ Modifica*!")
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

        context.user_data["current_workout"] = proposal
        save_last_proposal(proposal)
        ai_res = AIAnalysisResult(
            status="ready_for_preview",
            detected_workout_titles=[],
            extracted_ocr_text="",
            assistant_message=f"{mod_desc} Premi **🔄 Sostituisci vecchio** per salvarlo su Garmin Connect.",
            workout=proposal,
        )
        await send_analysis_response(query.message, ai_res, context)
        return

    if data.startswith("album:"):
        choice = data.split(":", 1)[1]
        photos: list[bytes] = context.user_data.pop("last_images_list", [])
        caption: str = context.user_data.get("last_raw_text", "")

        if not photos and not caption:
            await query.edit_message_text("⚠️ Foto scadute o non trovate. Rimandale pure in chat!")
            return

        context.user_data.pop("current_workout", None)
        save_last_proposal(None)
        save_session_meta(raw_text="", detected_titles=[], workout_queue=[], queue_index=0)

        if choice == "single":
            await safe_edit_text(query.message, "🤖 Unisco le foto ed estraggo un unico allenamento completo...")
            try:
                parser = GarminAIParser()
                result = await asyncio.to_thread(
                    parser.analyze_input,
                    user_text=caption if caption else "Unisci tutte queste foto in UN UNICO allenamento completo.",
                    images_list=photos if photos else None,
                    current_workout=None,
                    conversation_context=None,
                    force_single_workout=True,
                )
                await send_analysis_response(query.message, result, context)
            except Exception as e:
                logger.exception("Errore unione album singolo")
                await safe_edit_text(query.message, f"❌ Errore durante l'analisi: `{e}`")
            return

        elif choice == "multi":
            await safe_edit_text(query.message, "🔍 Analizzo le foto e individuo i singoli allenamenti distinti...")
            try:
                parser = GarminAIParser()
                ocr_result = await asyncio.to_thread(
                    parser.analyze_input,
                    user_text="Queste foto contengono più allenamenti distinti. Elenca tutti i titoli in detected_workout_titles e compila SUBITO il primo allenamento in workout.",
                    images_list=photos if photos else None,
                    current_workout=None,
                    conversation_context=caption if caption else None,
                    force_single_workout=False,
                )
                titles = ocr_result.detected_workout_titles or ["Allenamento 1", "Allenamento 2"]
                context.user_data["workout_queue"] = titles
                context.user_data["queue_index"] = 0
                context.user_data["last_raw_text"] = ocr_result.extracted_ocr_text or caption
                save_session_meta(
                    raw_text=ocr_result.extracted_ocr_text or caption,
                    workout_queue=titles,
                    queue_index=0,
                )
                if ocr_result.workout and ocr_result.workout.items:
                    ocr_result.status = "ready_for_preview"
                    await send_analysis_response(query.message, ocr_result, context)
                else:
                    await safe_edit_text(query.message, f"📑 Trovati {len(titles)} allenamenti! Iniziamo dal primo: *{titles[0]}*...")
                    first_res = await asyncio.to_thread(
                        parser.analyze_input,
                        user_text=f"Estrai SOLO l'allenamento '{titles[0]}' dalla scheda precedente.",
                        conversation_context=ocr_result.extracted_ocr_text or caption,
                        force_single_workout=True,
                    )
                    await send_analysis_response(query.message, first_res, context)
            except Exception as e:
                logger.exception("Errore flusso multi album")
                await safe_edit_text(query.message, f"❌ Errore: `{e}`")
            return

    if data == "list:close":
        try:
            await query.answer("Lista chiusa")
        except Exception:
            pass
        try:
            await query.message.delete()
        except Exception:
            await safe_edit_text(
                query.message,
                "📋 *Pannello allenamenti chiuso.*\n_Puoi riaprire la lista in qualsiasi momento con /lista._",
            )
        return

    if data.startswith("del_w:"):
        w_id = data.split(":", 1)[1]
        mgr = GarminWorkoutManager()
        try:
            await asyncio.to_thread(mgr.delete_workout, w_id)
            await query.answer(f"✅ Eliminato ID {w_id}!")
        except Exception as e:
            logger.warning(f"Errore delete_workout {w_id}: {e}")
            await query.answer(f"⚠️ Errore: {e}", show_alert=True)

        try:
            workouts = await asyncio.to_thread(mgr.list_workouts, 15)
        except Exception as e:
            await safe_edit_text(query.message, f"❌ Errore durante l'aggiornamento della lista: {e}")
            return

        if not workouts:
            await safe_edit_text(
                query.message,
                "🗑️ *Allenamento eliminato!*\n\n📭 Non ci sono più allenamenti salvati sul tuo Garmin Connect.",
            )
            return

        text_body, keyboard = format_workout_list_message_ptb(
            workouts, deleted_note=f"✅ _Eliminato con successo:_ `{w_id}`"
        )
        await safe_edit_text(query.message, text_body, reply_markup=keyboard)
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
                force_single_workout=True,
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

            # Se fa parte di una sequenza di allenamenti, passa automaticamente al prossimo!
            queue = context.user_data.get("workout_queue") or []
            q_idx = context.user_data.get("queue_index", 0)
            if queue and q_idx < len(queue) - 1:
                await proceed_next_queued_workout(context, query.message.chat_id, query.message)
            else:
                context.user_data["workout_queue"] = []
                context.user_data["queue_index"] = 0
                save_session_meta(None, None, [], 0)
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
    app.add_handler(CommandHandler(["programma", "settimana", "scheda"], cmd_programma))
    app.add_handler(CommandHandler(["lista", "list"], cmd_lista))
    app.add_handler(CommandHandler(["pesi", "carichi", "peso"], cmd_pesi))
    app.add_handler(CallbackQueryHandler(handle_callback))
    app.add_handler(MessageHandler(filters.PHOTO | (filters.TEXT & ~filters.COMMAND), handle_photo_or_text))
    app.add_error_handler(error_handler)

    app.run_polling(drop_pending_updates=False)



if __name__ == "__main__":
    main()
