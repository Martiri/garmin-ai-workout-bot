"""
Modulo per la gestione e sincronizzazione automatica dei token Garmin Connect.
Supporta:
1. File locale su disco (~/.garminconnect/garmin_tokens.json) con permessi 600.
2. Cloud Storage sicuro via Private GitHub Gist (per Vercel Serverless 24/7).
3. Fallback variabile GARMIN_TOKENS_B64.
"""
from __future__ import annotations

import base64
import json
import logging
import os
import urllib.request
from pathlib import Path
from typing import Optional

logger = logging.getLogger("token_storage")
DEFAULT_LOCAL_PATH = Path("~/.garminconnect/garmin_tokens.json").expanduser()


def get_gist_config() -> tuple[Optional[str], Optional[str]]:
    """Restituisce (gist_id, github_token) dalle variabili d'ambiente se configurati."""
    gist_id = os.environ.get("GITHUB_GIST_ID", "").strip().strip("'\"") or None
    gh_token = (
        os.environ.get("GITHUB_TOKEN", "").strip().strip("'\"")
        or os.environ.get("GH_TOKEN", "").strip().strip("'\"")
        or None
    )
    if not (gist_id and gh_token):
        try:
            from dotenv import load_dotenv
            env_file = Path(__file__).resolve().parent.parent / ".env"
            if env_file.exists():
                load_dotenv(dotenv_path=env_file)
            else:
                load_dotenv()
            gist_id = os.environ.get("GITHUB_GIST_ID", "").strip().strip("'\"") or None
            gh_token = (
                os.environ.get("GITHUB_TOKEN", "").strip().strip("'\"")
                or os.environ.get("GH_TOKEN", "").strip().strip("'\"")
                or None
            )
        except Exception:
            pass
    return gist_id, gh_token


def fetch_from_gist(gist_id: str, gh_token: str) -> Optional[str]:
    """Scarica il contenuto di garmin_tokens.json da un Gist privato."""
    gist_id = gist_id.strip().strip("'\"")
    gh_token = gh_token.strip().strip("'\"")
    url = f"https://api.github.com/gists/{gist_id}"
    req = urllib.request.Request(
        url,
        headers={
            "Authorization": f"Bearer {gh_token}",
            "User-Agent": "GarminAIWorkoutBot",
            "Accept": "application/vnd.github+json",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            files = data.get("files", {})
            for fname in ("garmin_tokens.json", "tokens.json"):
                if fname in files and "content" in files[fname]:
                    return files[fname]["content"]
            # Fallback: prendi il primo file valido presente nel Gist
            for f_info in files.values():
                if isinstance(f_info, dict) and "content" in f_info:
                    return f_info["content"]
    except Exception as e:
        logger.error(f"Impossibile leggere i token dal Gist {gist_id}: {e}")
    return None


def save_to_gist(gist_id: str, gh_token: str, content: str) -> bool:
    """Salva il contenuto di garmin_tokens.json nel Gist privato."""
    url = f"https://api.github.com/gists/{gist_id}"
    payload = json.dumps({"files": {"garmin_tokens.json": {"content": content}}}).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=payload,
        headers={
            "Authorization": f"Bearer {gh_token}",
            "User-Agent": "GarminAIWorkoutBot",
            "Accept": "application/vnd.github+json",
            "Content-Type": "application/json",
        },
        method="PATCH",
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            return resp.status == 200
    except Exception as e:
        logger.error(f"Errore aggiornamento Gist {gist_id}: {e}")
        return False
