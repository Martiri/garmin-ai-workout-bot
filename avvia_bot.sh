#!/usr/bin/env bash
# Script di avvio manuale per Garmin AI Workout Bot
cd "/home/franco/antigravity/brave-pythagoras" || exit 1

if [ ! -f ".env" ]; then
    cp ".env.example" ".env"
fi

echo "Avvio Garmin AI Workout Assistant..."
/home/franco/antigravity/brave-pythagoras/.venv/bin/python3 /home/franco/antigravity/brave-pythagoras/telegram_bot/bot.py
echo ""
read -rp "Premi INVIO per chiudere questa finestra..."
