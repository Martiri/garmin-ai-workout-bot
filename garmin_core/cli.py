#!/usr/bin/env python3
"""
CLI per gestire, visualizzare in anteprima e caricare allenamenti su Garmin Connect
direttamente da Antigravity o da terminale.

Comandi disponibili:
- list                       : Mostra gli ultimi allenamenti presenti su Garmin Connect
- search "parola chiave"     : Cerca un esercizio nel database dei 1548 esercizi Garmin
- preview <file.json>        : Mostra l'anteprima formattata di un file WorkoutProposal JSON
- upload <file.json> [--replace] : Carica il WorkoutProposal JSON su Garmin Connect
- delete <workout_id>        : Elimina un allenamento da Garmin Connect tramite ID
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

from garmin_core.garmin_client import GarminWorkoutManager
from garmin_core.workout_schema import (
    WorkoutProposal,
    format_workout_preview,
    load_garmin_exercises,
)


def cmd_list(limit: int) -> None:
    mgr = GarminWorkoutManager()
    user = mgr.get_user_name()
    workouts = mgr.list_workouts(limit=limit)
    print(f"👤 Account Garmin Connect: {user}")
    print(f"📋 Ultimi {len(workouts)} allenamenti salvati:\n")
    for w in workouts:
        w_id = w.get("workoutId")
        name = w.get("workoutName")
        sport = (w.get("sportType") or {}).get("sportTypeKey", "unknown")
        print(f"  • [{sport}] {name} (ID: {w_id})")


def cmd_search(query: str) -> None:
    exercises = load_garmin_exercises()
    tokens = [t.lower() for t in query.strip().split() if t]
    matches = []
    for ex in exercises:
        haystack = " ".join([
            ex.get("nome_italiano", ""),
            ex.get("nome_inglese", ""),
            ex.get("codice_categoria", ""),
            ex.get("codice_esercizio", ""),
            ex.get("muscoli_primari", ""),
        ]).lower()
        if all(tok in haystack for tok in tokens):
            matches.append(ex)

    print(f"🔍 Risultati per '{query}' ({len(matches)} trovati su {len(exercises)}):")
    for ex in matches[:30]:
        print(
            f"  • {ex['codice_categoria']} : {ex['codice_esercizio']} "
            f"-> {ex['nome_italiano']} ({ex['nome_inglese']}) [{ex['muscoli_primari']}]"
        )


def cmd_preview(json_file: str) -> None:
    p = Path(json_file)
    proposal = WorkoutProposal.model_validate_json(p.read_text(encoding="utf-8"))
    print(format_workout_preview(proposal))

    mgr = GarminWorkoutManager()
    existing = mgr.find_workouts_by_name(proposal.workout_name)
    if existing:
        ids = [str(w.get("workoutId")) for w in existing]
        print(
            f"\n⚠️ ATTENZIONE: Su Garmin Connect esiste già un allenamento chiamato "
            f"'{proposal.workout_name}' (ID: {', '.join(ids)})."
        )


def cmd_upload(json_file: str, replace: bool) -> None:
    p = Path(json_file)
    proposal = WorkoutProposal.model_validate_json(p.read_text(encoding="utf-8"))
    mgr = GarminWorkoutManager()
    res = mgr.upload_proposal(proposal, replace_existing=replace)
    if res["deletedIds"]:
        print(f"🔄 Sostituito allenamento precedente (ID eliminati: {res['deletedIds']})")
    print(f"✅ Allenamento '{res['workoutName']}' caricato con successo! Nuovo ID Garmin: {res['workoutId']}")


def cmd_delete(workout_id: str) -> None:
    mgr = GarminWorkoutManager()
    mgr.delete_workout(workout_id)
    print(f"🗑️ Allenamento ID {workout_id} eliminato da Garmin Connect.")


def cmd_coach(week: int, seduta: str, upload: bool, replace: bool) -> None:
    from garmin_core.coach_plan import build_coach_workout

    sedute = ["A", "B", "C"] if seduta.upper() == "ALL" else [seduta.upper()]
    out_dir = Path(__file__).resolve().parent.parent / "data" / "coach_proposals"
    out_dir.mkdir(parents=True, exist_ok=True)

    mgr = GarminWorkoutManager() if upload else None
    for s in sedute:
        p = build_coach_workout(s, week)
        out_path = out_dir / f"seduta_{s.lower()}_w{week}.json"
        out_path.write_text(p.model_dump_json(indent=2), encoding="utf-8")
        print(f"\n{'='*60}\n📄 Salvato in: {out_path}\n{'='*60}")
        print(format_workout_preview(p))
        if mgr is not None:
            res = mgr.upload_proposal(p, replace_existing=replace)
            if res["deletedIds"]:
                print(f"🔄 Sostituito allenamento precedente (ID eliminati: {res['deletedIds']})")
            print(f"✅ Caricato su Garmin Connect: '{res['workoutName']}' (ID: {res['workoutId']})")


def main() -> None:
    parser = argparse.ArgumentParser(description="Garmin AI Workout CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    p_list = sub.add_parser("list", help="Elenca gli allenamenti su Garmin Connect")
    p_list.add_argument("--limit", type=int, default=15)

    p_search = sub.add_parser("search", help="Cerca esercizi nel dizionario Garmin")
    p_search.add_argument("query", type=str)

    p_prev = sub.add_parser("preview", help="Mostra anteprima di un JSON WorkoutProposal")
    p_prev.add_argument("json_file", type=str)

    p_up = sub.add_parser("upload", help="Carica un JSON WorkoutProposal su Garmin Connect")
    p_up.add_argument("json_file", type=str)
    p_up.add_argument("--replace", action="store_true", help="Sovrascrive eventuale allenamento con lo stesso nome")

    p_del = sub.add_parser("delete", help="Elimina un allenamento per ID")
    p_del.add_argument("workout_id", type=str)

    p_coach = sub.add_parser("coach", help="Genera (e opzionalmente carica) le sedute A/B/C della scheda preparatore per la settimana W1-W8")
    p_coach.add_argument("--week", type=int, default=1, choices=range(1, 9), help="Settimana W1-W8 (default: 1)")
    p_coach.add_argument("--seduta", type=str, default="ALL", choices=["A", "B", "C", "ALL", "a", "b", "c", "all"], help="Seduta A, B, C oppure ALL")
    p_coach.add_argument("--upload", action="store_true", help="Carica direttamente su Garmin Connect")
    p_coach.add_argument("--replace", action="store_true", default=True, help="Sostituisce la versione precedente su Garmin Connect")

    args = parser.parse_args()
    if args.command == "list":
        cmd_list(args.limit)
    elif args.command == "search":
        cmd_search(args.query)
    elif args.command == "preview":
        cmd_preview(args.json_file)
    elif args.command == "upload":
        cmd_upload(args.json_file, args.replace)
    elif args.command == "delete":
        cmd_delete(args.workout_id)
    elif args.command == "coach":
        cmd_coach(args.week, args.seduta, args.upload, args.replace)


if __name__ == "__main__":
    main()

