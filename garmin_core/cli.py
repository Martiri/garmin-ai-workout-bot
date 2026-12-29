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

from dotenv import load_dotenv

load_dotenv()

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
    from garmin_core.coach_plan import (
        CORSA_10K_WEEK_CONFIG,
        build_coach_workout,
        build_corsa_10k_workout,
        build_cyclette_z2_workout,
        build_volpe_2_workout,
        build_volpe_running_workout,
    )

    sed_up = seduta.upper()
    out_dir = Path(__file__).resolve().parent.parent / "data" / "coach_proposals"
    out_dir.mkdir(parents=True, exist_ok=True)

    mgr = GarminWorkoutManager() if upload else None

    if sed_up == "VOLPE":
        p = build_volpe_running_workout(week)
        out_path = out_dir / f"volpe_w{week}.json"
        out_path.write_text(p.model_dump_json(indent=2), encoding="utf-8")
        print(f"\n{'='*60}\n📄 Salvato in: {out_path}\n{'='*60}")
        print(format_workout_preview(p))
        if mgr is not None:
            res = mgr.upload_proposal(p, replace_existing=replace)
            if res["deletedIds"]:
                print(f"🔄 Sostituito allenamento precedente (ID eliminati: {res['deletedIds']})")
            print(f"✅ Caricato su Garmin Connect: '{res['workoutName']}' (ID: {res['workoutId']})")
        return

    if sed_up in ("VOLPE_2", "VOLPE_2_A", "VOLPE_2_B"):
        v2_week = max(1, min(8, week))
        v2_sedute = ["A", "B"] if sed_up == "VOLPE_2" else [sed_up[-1]]
        for s in v2_sedute:
            p = build_volpe_2_workout(s, v2_week)
            out_path = out_dir / f"volpe2_{s.lower()}_w{v2_week}.json"
            out_path.write_text(p.model_dump_json(indent=2), encoding="utf-8")
            print(f"\n{'='*60}\n📄 Salvato in: {out_path}\n{'='*60}")
            print(format_workout_preview(p))
            if mgr is not None:
                res = mgr.upload_proposal(p, replace_existing=replace)
                if res["deletedIds"]:
                    print(f"🔄 Sostituito allenamento precedente (ID eliminati: {res['deletedIds']})")
                print(f"✅ Caricato su Garmin Connect: '{res['workoutName']}' (ID: {res['workoutId']})")
        return

    if sed_up in ("CYCLETTE", "CYCLETTE_Z2"):
        c_week = max(1, min(13, week))
        p = build_cyclette_z2_workout(c_week)
        out_path = out_dir / f"cyclette_z2_w{c_week}.json"
        out_path.write_text(p.model_dump_json(indent=2), encoding="utf-8")
        print(f"\n{'='*60}\n📄 Salvato in: {out_path}\n{'='*60}")
        print(format_workout_preview(p))
        if mgr is not None:
            res = mgr.upload_proposal(p, replace_existing=replace)
            if res["deletedIds"]:
                print(f"🔄 Sostituito allenamento precedente (ID eliminati: {res['deletedIds']})")
            print(f"✅ Caricato su Garmin Connect: '{res['workoutName']}' (ID: {res['workoutId']})")
        return

    if sed_up in ("MAR", "DOM", "CORSA_10K"):
        c_week = max(1, min(13, week))
        c_info = CORSA_10K_WEEK_CONFIG[c_week]
        available = ["MAR", "DOM"] if c_info.get("mar") else ["DOM"]
        if sed_up == "CORSA_10K":
            corsa_sedute = available
        elif sed_up in available:
            corsa_sedute = [sed_up]
        else:
            print(f"ℹ️ Da W2 è prevista 1 sola corsa dedicata/sett (Martedì riservato a Team Volpe 2 in W2–W9): genero solo Domenica (W{c_week}).")
            corsa_sedute = ["DOM"]
        for s in corsa_sedute:
            p = build_corsa_10k_workout(s, c_week)
            out_path = out_dir / f"corsa10k_{s.lower()}_w{c_week}.json"
            out_path.write_text(p.model_dump_json(indent=2), encoding="utf-8")
            print(f"\n{'='*60}\n📄 Salvato in: {out_path}\n{'='*60}")
            print(format_workout_preview(p))
            if mgr is not None:
                res = mgr.upload_proposal(p, replace_existing=replace)
                if res["deletedIds"]:
                    print(f"🔄 Sostituito allenamento precedente (ID eliminati: {res['deletedIds']})")
                print(f"✅ Caricato su Garmin Connect: '{res['workoutName']}' (ID: {res['workoutId']})")
        return

    sedute = ["A", "B", "C"] if sed_up == "ALL" else [sed_up]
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


def cmd_refresh() -> None:
    """Verifica e rinnova i token Garmin Connect memorizzati localmente e su Gist."""
    import base64
    from garminconnect import Garmin
    from garmin_core.token_storage import (
        DEFAULT_LOCAL_PATH,
        fetch_from_gist,
        get_gist_config,
        save_to_gist,
    )

    gist_id, gh_token = get_gist_config()
    token_dir = DEFAULT_LOCAL_PATH.parent
    token_file = DEFAULT_LOCAL_PATH
    token_dir.mkdir(parents=True, exist_ok=True)

    # Se c'è un Gist configurato, sincronizza con l'ultima versione cloud
    if gist_id and gh_token:
        cloud_tok = fetch_from_gist(gist_id, gh_token)
        if cloud_tok:
            token_file.write_text(cloud_tok, encoding="utf-8")
            token_file.chmod(0o600)

    if not token_file.exists():
        print(f"❌ File token non trovato in {token_file}. Esegui prima 'login'.")
        sys.exit(1)

    try:
        client = Garmin()
        client.login(str(token_dir))
        c = client.client

        # Verifica e rinnova la sessione OAuth se necessario
        c._refresh_session()
        c.dump(str(token_dir))
        if token_file.exists():
            token_file.chmod(0o600)
            if gist_id and gh_token:
                save_to_gist(gist_id, gh_token, token_file.read_text(encoding="utf-8"))
                print(f"☁️ Token sincronizzati automaticamente sul Private Gist ({gist_id})!")

        name = client.get_full_name() or "Utente Garmin"
        print(f"✅ Token Garmin Connect verificato e rinnovato con successo per: {name}!")
        print(f"📁 Salvato in {token_file} (permessi 600).")

        # Controllo automatico e notifica di nuovi allenamenti con carichi
        try:
            from garmin_core.weight_tracker import scan_and_sync_recent_activities
            mgr = GarminWorkoutManager()
            synced = scan_and_sync_recent_activities(mgr, max_activities=10, notify_telegram=True)
            if synced:
                print(f"🏋️ Rilevate {len(synced)} nuove attività con pesi; inviata notifica Telegram di consenso.")
            else:
                print("ℹ️ Nessun nuovo carico da sincronizzare.")
        except Exception as e_w:
            print(f"⚠️ Controllo pesi completato con avviso: {e_w}")
    except Exception as e:
        print(f"❌ Errore durante il rinnovo del token Garmin: {e}")
        sys.exit(1)


def cmd_sync_weights(
    activity_id: int | None = None,
    seduta: str | None = None,
    week: int | None = None,
    apply_direct: bool = False,
) -> None:
    """Ispeziona le attività Garmin e sincronizza o applica i carichi registrati."""
    from garmin_core.weight_tracker import (
        apply_weights_to_garmin,
        scan_and_sync_recent_activities,
    )

    mgr = GarminWorkoutManager()
    print("🔍 Scansione attività recenti su Garmin Connect...")
    results = scan_and_sync_recent_activities(
        mgr,
        max_activities=15,
        force_activity_id=activity_id,
        notify_telegram=True,
    )
    if not results:
        print("ℹ️ Nessuna nuova attività di forza rilevata o nessun nuovo carico.")
    else:
        for r in results:
            print(f"✅ Rilevata attività: {r['activity_name']} (ID: {r['activity_id']})")
            print(f"   Seduta: {r['seduta']} (W{r['week']})")
            for k, w in r["weights"].items():
                print(f"   • {k}: {w:g} kg")

    if apply_direct and seduta:
        s_up = seduta.upper()
        res = apply_weights_to_garmin(mgr, seduta=s_up, week=week)
        print(f"🚀 Applicati carichi a Garmin Connect: '{res['workout_name']}' (ID: {res['workout_id']})")


def cmd_login(email: str | None, password: str | None, upload_w1: bool) -> None:
    import base64
    import getpass
    from garminconnect import Garmin

    if not email:
        email = input("📧 Email Garmin Connect: ").strip()
    if not password:
        password = getpass.getpass("🔑 Password Garmin Connect: ").strip()

    token_dir = Path("~/.garminconnect").expanduser()
    token_dir.mkdir(parents=True, exist_ok=True)
    token_dir.chmod(0o700)

    client = Garmin(email=email, password=password, prompt_mfa=lambda: input("🔢 Codice MFA Garmin (se richiesto): ").strip())
    client.login()
    client.garth.dump(str(token_dir)) if hasattr(client, "garth") else client.client.dump(str(token_dir))
    token_file = token_dir / "garmin_tokens.json"
    if token_file.exists():
        token_file.chmod(0o600)
    print(f"✅ Login effettuato come: {client.get_full_name()}! Token salvato in {token_file}")

    if token_file.exists():
        b64_str = base64.b64encode(token_file.read_bytes()).decode("utf-8")
        print("\n📋 Valore aggiornato per GARMIN_TOKENS_B64 (Vercel):")
        print(b64_str)

    if upload_w1:
        print("\n🚀 Caricamento automatico di Lunedì (Seduta A), Mercoledì (Seduta B) e Venerdì (Seduta C) - W1...")
        cmd_coach(week=1, seduta="ALL", upload=True, replace=True)


def cmd_briefing(days: int = 14, out_dir: str | None = None, summary_only: bool = False) -> None:
    """Genera lo snapshot completo Garmin Connect (briefing + charts) per Antigravity."""
    import time
    from garmin_core.briefing_data import build_full_local_briefing

    t0 = time.time()
    client = GarminWorkoutManager().connect()
    briefing, charts = build_full_local_briefing(
        client,
        days_wellness=7,
        days_activities=days,
        limit_activities=20,
        limit_charts=12,
    )
    elapsed = time.time() - t0

    b_str = json.dumps(briefing, ensure_ascii=False, separators=(",", ":"))
    c_str = json.dumps(charts, ensure_ascii=False, separators=(",", ":"))

    if out_dir:
        out_p = Path(out_dir)
        out_p.mkdir(parents=True, exist_ok=True)
        b_path = out_p / "garmin_coach_briefing.json"
        c_path = out_p / "garmin_activity_charts.json"
        b_path.write_text(b_str, encoding="utf-8")
        c_path.write_text(c_str, encoding="utf-8")
        print(f"Salvato {b_path} ({len(b_str)} B) e {c_path} ({len(c_str)} B) in {elapsed:.1f}s")

    if summary_only or not out_dir:
        phys = briefing.get("athlete_physiology") or {}
        vo2 = phys.get("vo2_max") or {}
        lt = phys.get("lactate_threshold") or {}
        ts = phys.get("training_status") or {}
        rd = (phys.get("training_readiness") or {}).get("current") or {}
        rp = phys.get("race_predictions") or {}
        print(f"Snapshot Garmin ({elapsed:.1f}s) | briefing={len(b_str)} B | charts={len(c_str)} B")
        print(f"  VO2 Max: {vo2.get('running_precise', vo2.get('running', '-'))} ({vo2.get('date', '-')})")
        print(f"  Soglia LT: {lt.get('pace_min_km', '-')} /km | {lt.get('hr_bpm', '-')} bpm | {lt.get('power_w', '-')} W")
        print(f"  Status: {ts.get('phrase', '-')} | Acuto {ts.get('acute_load', '-')} / Cronico {ts.get('chronic_load', '-')} | ACWR {ts.get('acwr', '-')} ({ts.get('acwr_status', '-')})")
        print(f"  Readiness: {rd.get('score', '-')} ({rd.get('level', '-')}) | Recupero: {rd.get('recovery_time_hours', '-')} h")
        if rp:
            print(f"  Race Pred: 5K {rp.get('5k')} | 10K {rp.get('10k')} (delta 90g: {rp.get('delta_90d_10k_sec', 0)}s)")
        daily = (briefing.get("recovery_7d") or {}).get("daily") or []
        if daily:
            today = daily[0]
            print(
                f"  Oggi ({today.get('date')}): sonno={round(today.get('sleep_duration_seconds', 0)/3600, 2)}h "
                f"(score {today.get('sleep_score')}, need {today.get('sleep_need_min')}m) | "
                f"HRV={today.get('hrv_rmssd')}ms [{today.get('hrv_baseline_low')}-{today.get('hrv_baseline_upper')}] ({today.get('hrv_status')}) | "
                f"Passi={today.get('steps')}/{today.get('step_goal')} | Stress={today.get('avg_stress')} ({today.get('stress_qualifier')}) | "
                f"Idrat={today.get('hydration_ml')}/{today.get('hydration_goal_ml')}ml"
            )
        acts = briefing.get("recent_activities_14d") or []
        print(f"  Attivita ({len(acts)} ultimi {days}g) | Grafici ({len(charts.get('activities') or [])}):")
        for a in acts[:5]:
            print(f"    - {a.get('date')} [{a.get('sport_type')}] {a.get('name')} | {round(a.get('duration_seconds', 0)/60, 1)}m | {len(a.get('laps') or [])} lap")


def main() -> None:
    parser = argparse.ArgumentParser(description="Garmin AI Workout CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    p_login = sub.add_parser("login", help="Effettua il login a Garmin Connect e rigenera ~/.garminconnect/garmin_tokens.json")
    p_login.add_argument("--email", type=str, default=None, help="Email Garmin Connect")
    p_login.add_argument("--password", type=str, default=None, help="Password Garmin Connect")
    p_login.add_argument("--upload-w1", action="store_true", help="Carica subito le 3 sedute W1 dopo il login")

    p_refresh = sub.add_parser("refresh", help="Rinnova automaticamente i token di accesso Garmin Connect")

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

    p_coach = sub.add_parser("coach", help="Genera (e opzionalmente carica) le sedute A/B/C (W1-W8), VOLPE (W1-W9), VOLPE_2 (W1-W8) o CORSA_10K (W1-W13)")
    p_coach.add_argument("--week", type=int, default=1, choices=range(1, 14), help="Settimana W1-W13 (default: 1)")
    p_coach.add_argument(
        "--seduta",
        type=str,
        default="ALL",
        choices=[
            "A", "B", "C", "ALL", "VOLPE", "VOLPE_2", "VOLPE_2_A", "VOLPE_2_B", "MAR", "DOM", "CORSA_10K", "CYCLETTE", "CYCLETTE_Z2",
            "a", "b", "c", "all", "volpe", "volpe_2", "volpe_2_a", "volpe_2_b", "mar", "dom", "corsa_10k", "cyclette", "cyclette_z2",
        ],
        help="Seduta A, B, C, ALL, VOLPE, VOLPE_2, VOLPE_2_A, VOLPE_2_B, MAR, DOM, CORSA_10K, CYCLETTE o CYCLETTE_Z2",
    )
    p_coach.add_argument("--upload", action="store_true", help="Carica direttamente su Garmin Connect")
    p_coach.add_argument("--replace", action="store_true", default=True, help="Sostituisce la versione precedente su Garmin Connect")

    p_sync_w = sub.add_parser("sync-weights", help="Sincronizza i carichi registrati sull'orologio dalle attività svolte")
    p_sync_w.add_argument("--activity-id", type=int, default=None, help="ID specifico dell'attività da cui estrarre i pesi")
    p_sync_w.add_argument("--seduta", type=str, default=None, choices=["A", "B", "C", "a", "b", "c"], help="Seduta a cui applicare i pesi su Garmin")
    p_sync_w.add_argument("--week", type=int, default=None, help="Settimana target (default: settimana corrente)")
    p_sync_w.add_argument("--apply", action="store_true", help="Carica direttamente l'allenamento aggiornato su Garmin Connect")

    p_brief = sub.add_parser("briefing", help="Esporta/riassume i dati completi Garmin (fisiologia, recovery, lap e grafici)")
    p_brief.add_argument("--days", type=int, default=14, help="Finestra giorni per le attività (default: 14)")
    p_brief.add_argument("--out-dir", type=str, default=None, help="Cartella dove salvare garmin_coach_briefing.json e garmin_activity_charts.json")
    p_brief.add_argument("--summary", action="store_true", help="Stampa anche il riepilogo leggibile")

    args = parser.parse_args()
    if args.command == "login":
        cmd_login(args.email, args.password, args.upload_w1)
    elif args.command == "refresh":
        cmd_refresh()
    elif args.command == "list":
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
    elif args.command == "sync-weights":
        cmd_sync_weights(args.activity_id, args.seduta, args.week, args.apply)
    elif args.command == "briefing":
        cmd_briefing(args.days, args.out_dir, args.summary)


if __name__ == "__main__":
    main()


