#!/usr/bin/env python3
"""
Utility per configurare o rimuovere il Webhook di Telegram per Vercel
e per stampare il token Garmin codificato in Base64 pronto per le Environment Variables.
"""
from __future__ import annotations

import base64
import json
import os
import sys
import urllib.request
from pathlib import Path
from dotenv import load_dotenv

PROJECT_ROOT = Path(__file__).resolve().parent.parent
load_dotenv(PROJECT_ROOT / ".env")


def get_bot_token() -> str:
    token = os.environ.get("TELEGRAM_BOT_TOKEN", "").strip()
    if not token or "INSERISCI_QUI" in token:
        print("❌ TELEGRAM_BOT_TOKEN mancante nel file .env!")
        sys.exit(1)
    return token


def print_garmin_b64() -> None:
    token_file = Path("~/.garminconnect/garmin_tokens.json").expanduser()
    if not token_file.exists():
        print(f"❌ File token Garmin non trovato in: {token_file}")
        return
    b64_str = base64.b64encode(token_file.read_bytes()).decode("utf-8")
    print("=" * 65)
    print("📋 COPIA IL SEGUENTE VALORE PER LA VARIABILE 'GARMIN_TOKENS_B64' SU VERCEL:")
    print("=" * 65)
    print(b64_str)
    print("=" * 65)


def set_webhook(url: str) -> None:
    token = get_bot_token()
    endpoint = f"https://api.telegram.org/bot{token}/setWebhook?url={url}"
    req = urllib.request.Request(endpoint)
    with urllib.request.urlopen(req) as resp:
        res = json.loads(resp.read().decode("utf-8"))
        print(f"Risultato impostazione Webhook ({url}): {res}")


def delete_webhook() -> None:
    token = get_bot_token()
    endpoint = f"https://api.telegram.org/bot{token}/deleteWebhook"
    req = urllib.request.Request(endpoint)
    with urllib.request.urlopen(req) as resp:
        res = json.loads(resp.read().decode("utf-8"))
        print(f"Risultato rimozione Webhook: {res}")


def get_webhook_info() -> None:
    token = get_bot_token()
    endpoint = f"https://api.telegram.org/bot{token}/getWebhookInfo"
    req = urllib.request.Request(endpoint)
    with urllib.request.urlopen(req) as resp:
        res = json.loads(resp.read().decode("utf-8"))
        print("Stato attuale Webhook:")
        print(json.dumps(res, indent=2))


def register_commands() -> None:
    token = get_bot_token()
    commands = [
        {"command": "lista", "description": "📋 Vedi, modifica (✏️) o elimina i tuoi allenamenti su Garmin"},
        {"command": "settimana", "description": "📅 Cambia settimana (W1-W8) alle 3 sedute del preparatore"},
        {"command": "pesi", "description": "⚖️ Vedi e sincronizza i carichi registrati sull'orologio"},
        {"command": "annulla", "description": "🗑️ Azzera l'allenamento o le foto in attesa"},
        {"command": "start", "description": "👋 Guida e stato connessione Garmin Connect"},
    ]
    for scope in ({"type": "default"}, {"type": "all_private_chats"}):
        req = urllib.request.Request(
            f"https://api.telegram.org/bot{token}/setMyCommands",
            data=json.dumps({"commands": commands, "scope": scope}).encode("utf-8"),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=15) as resp:
            print(f"setMyCommands ({scope['type']}): {resp.read().decode('utf-8')}")


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print("Uso:")
        print("  python3 scripts/setup_webhook.py b64                  -> Mostra la stringa GARMIN_TOKENS_B64")
        print("  python3 scripts/setup_webhook.py set <URL_VERCEL>     -> Imposta il Webhook su Telegram")
        print("  python3 scripts/setup_webhook.py delete               -> Elimina il Webhook (torna a polling locale)")
        print("  python3 scripts/setup_webhook.py info                 -> Controlla lo stato del Webhook")
        print("  python3 scripts/setup_webhook.py commands             -> Registra il menu comandi '/' su Telegram")
        sys.exit(0)

    cmd = sys.argv[1].lower()
    if cmd == "b64":
        print_garmin_b64()
    elif cmd == "set" and len(sys.argv) > 2:
        set_webhook(sys.argv[2])
    elif cmd == "delete":
        delete_webhook()
    elif cmd == "info":
        get_webhook_info()
    elif cmd == "commands":
        register_commands()
    else:
        print(f"Comando non riconosciuto: {cmd}")

