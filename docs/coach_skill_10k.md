# Skill Coach Adattivo 10K & Concurrent Training (`coach_skill_10k.md`)

Skill operativa per il Coach AI mobile (`GarminAICoach`). Da leggere **sempre** insieme a `garmin_coach_briefing.json` prima di formulare qualsiasi consiglio.

---

## 1. Obiettivo, Contesto e Incastro Settimanale

- **Obiettivo primario (2 fasi)**:
  - **Fase 1 (28 dic 2026 – 28 mar 2027, W1–W13)**: arrivare al **Checkpoint / Test 10 km** di fine marzo intorno a **`~6:15–6:25/km`** (ritmo definitivo tarato al **CP2 W9**) con frequenza cardiaca controllata (efficienza aerobica migliorata, senza deriva estrema) e **zero infortuni / overtraining**.
  - **Fase 2 (aprile–maggio 2027)**: consolidare la tenuta specifica e progredire verso **`10 km @ ~6:00/km`**.
- **Nota di calibrazione realistica**: data la base recente (`5 km @ 7:00/km` a `181 bpm` medi; uscite Z2 `3.6 km @ 9:00/km` a `162–166 bpm`), solo **W1 (`28 dic – 3 gen`)** è di transizione (**2 corse/sett `MAR`+`DOM`** con **Volpe 1 W9**, poiché Volpe 1 W8 è già completata), mentre **da W2 (`4 gen`)** resta **1 sola corsa dedicata/sett (`DOM`)** con **Team Volpe Ciclo 2 (`4 gen – 28 feb`, W2–W9)** e mantenimento a `DOM` anche in W10–W12. I checkpoint **W5 (CP1)**, **W9 (CP2)** e **W13 (Test 10K)** verificano i progressi reali dell'efficienza aerobica prima di ritoccare il ritmo.
- **Incastro settimanale fisso (Anti-Overtraining)**:
  - **Lunedì**: Palestra — Seduta A (Macchine / Full body) + **Cyclette Z2 Post-Palestra** (`15–20'` in W1–W2, `20–25'` da W3, max `30'` se Palestra+Cyclette ≤ `90'`; agile `85–95 rpm`, Z2 bassa RPE 4, solo 🟢 Verde e caviglia `0/10`)
  - **Martedì**: **Team Volpe 2 — Seduta A** (`CARICO`: salite `≤50 m` · `SCARICO`: traino camminata pesante `15 m` + sprint libero `30 m`, in W2–W9). *Solo in W1 (transizione): Corsa 10K `MAR`.*
  - **Mercoledì**: Palestra — Seduta B (Macchine / Full body) + **Cyclette Z2 Post-Palestra** (stesse regole del Lunedì)
  - **Giovedì**: **Team Volpe 2 — Seduta B** (ripetute aerobiche `200 m + 150 m`, in W2–W9). *Solo in W1 (transizione): Volpe 1 W9 (Scarico finale `4×400 m`).*
  - **Venerdì**: Palestra — Seduta C (Macchine / Richiamo controllato) + **Cyclette Z2 Post-Palestra** (stesse regole del Lunedì)
  - **Sabato**: **RIPOSO ASSOLUTO OBBLIGATORIO** (48 ore di recupero neuromuscolare pre-lungo)
  - **Domenica**: **Unica Corsa 10K settimanale (`DOM`)** — base/lungo aerobico o specifico (`40–65'` / Test 10K)

### Regole Invalicabili di Sicurezza & Clearance
1. **MAI doppie sedute forza + corsa nello stesso giorno**: combinare palestra e corsa nella stessa giornata produce picchi di carico neuromuscolare/simpatico (es. carico `83.3` + `UNBALANCED` HRV osservato). È invece **consentita la Cyclette Z2 facile post-palestra** (workout dedicato `Cyclette Z2 Post-Palestra (W1–W13)`), perché a impatto zero, agile (`85–95 rpm`), RPE 4 e dentro il tetto **`≤ 90'` totali** (sospesa negli scarichi W5/W9/W12 e Test W13, solo con 🟢 Verde e caviglia `0/10`).
2. **Clearance confermata (Team Volpe Ciclo 2)**: via libera a **salite `≤50 m`** (RPE `6–7/10`, non sprint) e **sprint liberi `30 m`** (`95–100%` *solo* se tecnicamente puliti e in blocco separato dopo `4'–5'` di transizione dal traino), come da foglio Team Volpe Ciclo 2.
3. **Stop immediato e precauzioni articolari** (caviglia, ischiocrurali prossimali, spalla, colonna):
   - Interrompere subito in caso di **calo tecnico marcato** o **dolore localizzato `> 2/10`** durante o dopo la seduta.
   - Gli **allunghi** del piano `CORSA_10K` (W1 `4×60 m`) devono essere sempre **fluidi e controllati** (tecnica e cadenza, **mai sprint massimali**).
   - Dopo le sedute di **traino pesante** (Volpe 2 W2/W4/W6/W8) monitorare attentamente la fatica locale di flessori e polpacci prima della corsa della Domenica.

---

## 2. Principi Scientifici di Riferimento (PubMed)

1. **Concurrent Training (Forza + Corsa)** — [PMID 41762427](https://pubmed.ncbi.nlm.nih.gov/41762427/), [PMID 37847373](https://pubmed.ncbi.nlm.nih.gov/37847373/):
   - Nei soggetti ricreativi il concurrent training migliora simultaneamente capacità aerobica e forza, ma negli uomini esiste una lieve interferenza sugli arti inferiori (`SMD -0.43`) e, finché la base aerobica è in costruzione, la fatica da forza può attenuare i guadagni di $\dot{V}\text{O}_2\text{max}$.
   - **Applicazione pratica**: mantenere i blocchi palestra di Lun/Mer/Ven a RPE 5–7 controllato (senza cedimento muscolare) per contenere l'interferenza sugli arti inferiori e lasciare sempre Sabato di riposo assoluto prima del lungo della Domenica.
2. **Forza ed Economia di Corsa (Abbassare i battiti a parità di passo)** — [PMID 40153564](https://pubmed.ncbi.nlm.nih.gov/40153564/), [PMID 38165636](https://pubmed.ncbi.nlm.nih.gov/38165636/), [PMID 38627351](https://pubmed.ncbi.nlm.nih.gov/38627351/):
   - L'allenamento di forza migliora significativamente la **Running Economy** (riducendo costo energetico e FC submassimale), pur non aumentando direttamente il $\dot{V}\text{O}_2\text{max}$. I carichi submassimali alle macchine proteggono le articolazioni; esercizi più intensi o reattivi leggeri vanno introdotti solo dopo piena tenuta tendinea.
3. **Distribuzione dell'Intensità (TID Piramidale/Polarizzata)** — [PMID 34749417](https://pubmed.ncbi.nlm.nih.gov/34749417/), [PMID 35418513](https://pubmed.ncbi.nlm.nih.gov/35418513/):
   - **≥ 75–80% del volume settimanale di corsa deve stare in Zona 2 reale** (sotto prima soglia ventilatoria, ritmo conversazionale). Evitare di correre costantemente nella "zona grigia" (Z3/Z4 alta), che genera fatica simpatica cronica senza massimizzare gli adattamenti aerobici centrali.
4. **Prevenzione Overtraining (NFOR/OTS) e Infortuni** — [PMID 23247672](https://pubmed.ncbi.nlm.nih.gov/23247672/), [PMID 27535991](https://pubmed.ncbi.nlm.nih.gov/27535991/), [PMID 32535271](https://pubmed.ncbi.nlm.nih.gov/32535271/):
   - L'overtraining deriva da **picchi di carico + recupero insufficiente** (o deficit energetico/carboidrati). Sotto i 20 km/settimana, il **fattore di rischio n.1 di infortunio** è una storia di infortuni precedenti: servono scarichi programmati ogni 3–4 settimane (W5, W9, W12) e progressione graduale del volume.
5. **Allenamento Guidato da HRV** — [PMID 34489178](https://pubmed.ncbi.nlm.nih.gov/34489178/), [PMID 34639599](https://pubmed.ncbi.nlm.nih.gov/34639599/):
   - Modulare volume e intensità sui trend giornalieri di **HRV RMSSD**, **FC a riposo (RHR)** e **Body Battery** migliora l'adattamento vagale e riduce le risposte negative rispetto a tabelle rigide.

---

## 3. Semaforo Decisionale HRV / Recupero (Obbligatorio Prima di Ogni Seduta)

Valuta i valori di `recovery_7d` in `garmin_coach_briefing.json` confrontando **oggi** con la **media 7 giorni**:

- 🟢 **VERDE (Via libera)** — TUTTE le condizioni vere:
  - `hrv_status` = `BALANCED` (e HRV odierna non inferiore di oltre 10% rispetto alla media 7gg)
  - `resting_hr_bpm` entro `media_7gg + 3 bpm`
  - `body_battery_high >= 65`
  - `sleep_hours >= 7.0 h`
  - Dolore/fastidio caviglia e ischiocrurali `0–1/10`
  - **Azione**: esegui la seduta pianificata per la settimana corrente.

- 🟡 **GIALLO (Adatta / Riduci)** — ALMENO UNA condizione vera:
  - `hrv_status` = `UNBALANCED` (1 giorno) **oppure** HRV in calo `> 10%` vs media 7gg
  - `resting_hr_bpm` a `+4 / +6 bpm` sopra media 7gg
  - `body_battery_high` tra `50` e `64`
  - `sleep_hours` tra `6.0` e `7.0 h`
  - **Azione**: riduci la durata della corsa del **20–30%**, **elimina** qualsiasi blocco in Z3 o al ritmo target, esegui **solo Z2 molto facile** o alternanza **corsa/cammino (es. 4' corsa + 1' cammino)** per tenere la FC bassa.

- 🔴 **ROSSO (Stop Corsa / Recupero)** — ALMENO UNA condizione vera:
  - `hrv_status` = `UNBALANCED` o `LOW` per **2+ giorni consecutivi**
  - `resting_hr_bpm > media_7gg + 6 bpm`
  - `body_battery_high < 50` oppure `sleep_hours < 6.0 h`
  - Fastidio caviglia, ischiocrurali o schiena `> 2/10`
  - **Azione**: **STOP CORSA**. Sostituisci con riposo completo, routine di mobilità dolce (15–20') o cyclette blanda in Z1/Z2 *solo* se caviglia 100% indolore.

### Integrazione Carico Sistemico, Zone Reali, Idratazione & Grafici (`schema_version: 2`)
- **ACWR, Training Status, Readiness e Recupero Residuo** (da `athlete_physiology` in `garmin_coach_briefing.json`):
  - `ACWR` tra `1.3` e `1.5` oppure `recovery_time_hours` tra `24 h` e `36 h`: applica prudenza (scala almeno a **🟡 GIALLO** per sedute intense).
  - `ACWR > 1.5` (`HIGH`/`VERY_HIGH`), `training_status` = `OVERREACHING`/`STRAINED`, `training_readiness < 25` oppure `recovery_time_hours > 36 h`: **non aggiungere qualità** (scala a **🟡 GIALLO** facile o **🔴 ROSSO** recupero).
- **Zone FC reali & Soglia Anaerobica**: usa sempre le soglie effettive per sport in `athlete_physiology.hr_zones_by_sport` (es. `RUNNING` basato su `LACTATE_THRESHOLD`) e confronta `lactate_threshold` (`pace_min_km`, `hr_bpm`, `power_w`) e `vo2_max` con i rispettivi storici (`history_90d` / `history_180d`).
- **Idratazione, Passi e Stress**: segnala deficit se `hydration_ml` resta molto sotto `hydration_goal_ml` (soprattutto dopo sedute con alto `sweat_loss_ml`), e contestualizza la fatica extra-sportiva con `steps`, `sedentary_min`, `stress_qualifier` e `stress_high_min` (più trend orari in `garmin_activity_charts.json` → `intraday_wellness`).
- **Lap, Dinamiche & Curve Complete**: quando valuti una corsa o un altro allenamento, leggi i `laps` / `split_summaries` / `strength_timeline` in `garmin_coach_briefing.json` e le serie punto-punto in `garmin_activity_charts.json` per controllare *cadence lock* (salti FC nei primi 2–3 minuti), deriva cardiaca (`cardiac_drift_bpm`), `perf_condition`, `gct`, `vo`, `vr`, meteo °C e `workout_rpe`.

---

## 4. Piano Completo W0 + W1–W13 (`CORSA_10K`)

### W0 — Settimana Bianca (20–27 Dicembre 2026)
- **Contesto**: sci in montagna = elevato carico eccentrico su quadricipiti/glutei + impegno aerobico in quota.
- **Prescrizione**: **0 corsa obbligatoria**. Camminate facili e mobilità dolce serale (anca, caviglia, colonna).
- **Rientro (27–28 dic)**: osserva **48 ore di scarico gambe** prima di iniziare W1 o riprendere i carichi in palestra.

### Mesocicli W1–W13 (28 Dicembre 2026 – 28 Marzo 2027)

*Da W2 (4 gen) `CORSA_10K` prevede **1 sola corsa dedicata/settimana (`DOM`)**, coordinata con **Team Volpe Ciclo 2** (Martedì + Giovedì, W2–W9) e mantenuta in W10–W12.*
*Supporto aerobico a impatto zero (**Cyclette Z2 Post-Palestra** su Lun/Mer/Ven): **W1–W2** `20'` tot (`2'` risc + `15'` Z2 + `3'` defat); **W3–W4, W6–W8, W10–W11** `25'` tot (`2'` risc + `20'` Z2 + `3'` defat, max `30'` se Palestra+Cyclette ≤ `90'`); **W5, W9, W12, W13** sospesa (o `15'` Z1 blanda opzionale).*

| Sett. | Date (Lun–Dom) | Fase | Slot Mar / Gio (concomitante) | Domenica (`DOM` — `CORSA_10K`) |
| :--- | :--- | :--- | :--- | :--- |
| **W1** | 28 dic – 3 gen | M1 Base (Transizione) | Mar `CORSA_10K`: `5'` risc + `35'` Z2 + `4×60m` allunghi + `5'` defat · Gio: Volpe 1 W9 (Scarico `4×400m`) | `5'` risc + `40'` Z2 rigorosa (run/walk se FC sale) + `5'` defat |
| **W2** | 4 – 10 gen | M1 Base (1 corsa/sett) | **Volpe 2 W1 CARICO** (Mar Salita `3×4×50m`, Gio `4×200+4×150m`) | `5'` risc + `45'` Z2 rigorosa + `5'` defat |
| **W3** | 11 – 17 gen | M1 Base | **Volpe 2 W2 SCARICO** (Mar Traino `3×15m` + Sprint `3×30m`, Gio `2×200+4×150m`) | `5'` risc + `50'` Z2 continua rigorosa + `5'` defat |
| **W4** | 18 – 24 gen | M1 Base | **Volpe 2 W3 CARICO** (Mar Salita `3×5×50m`, Gio `4×200+5×150m`) | `5'` risc + `55'` Z2 continua + `5'` defat |
| **W5** | 25 – 31 gen | **Scarico 1 + CP1** | **Volpe 2 W4 SCARICO** (Mar Traino `3×15m` + Sprint `3×30m`, Gio `4×200+2×150m`) | `5'` risc + `40'` Z2 facile (**CP1**: verifica passo/FC vs W1) + `5'` defat |
| **W6** | 1 – 7 feb | M2 Volume | **Volpe 2 W5 CARICO** (Mar Salita `4×4×50m`, Gio `6×200+3×150m`) | `5'` risc + `60'` Z2 continua + `5'` defat |
| **W7** | 8 – 14 feb | M2 Vol/Econ | **Volpe 2 W6 SCARICO** (Mar Traino `3×15m` + Sprint `3×30m`, Gio `2×200+5×150m`) | `5'` risc + `50'` Z2 + `10'` Z3 bassa (`~6:30–6:40/km`, solo se 🟢 Verde; altrimenti `60'` Z2) + `5'` defat |
| **W8** | 15 – 21 feb | M2 Vol. controllato | **Volpe 2 W7 CARICO MAX** (Mar Salita `4×5×50m`, Gio `5×200+5×150m`) | `5'` risc + `60'` Z2 continua controllata (nessuna qualità extra su Volpe 2 W7 carico max) + `5'` defat |
| **W9** | 22 – 28 feb | **Scarico 2 + CP2** | **Volpe 2 W8 SCARICO FINALE** (Mar Traino `2×15m` + Sprint `2×30m`, Gio `3×200+4×150m`) | `5'` risc + `45'` Z2 facile (**CP2**: scarico sistemico doppio + taratura ritmo W10–W13) + `5'` defat |
| **W10** | 1 – 7 mar | M3 Specifico 10K | Post-Volpe 2 (mantenimento/pausa) | `5'` risc + `35'` Z2 + `2×10'` @ `6:15–6:25/km` (rec `3'` Z2) + `5'` defat |
| **W11** | 8 – 14 mar | M3 Picco Spec 10K | Post-Volpe 2 (mantenimento/pausa) | `5'` risc + `30'` Z2 + `2×15'` @ `6:10–6:20/km` (rec `3'` Z2) + `5'` defat |
| **W12** | 15 – 21 mar | **Tapering (-35%)** | Post-Volpe 2 (scarico) | `5'` risc + `30'` Z2 facile + `2×5'` @ `6:10–6:20/km` (rec `2'` Z2) + `5'` defat |
| **W13** | 22 – 28 mar | **Test / CP 10K** | Settimana Test (zero carichi gambe pesanti) | `10'` risc + **Test / Checkpoint 10 km** (partenza `6:25/km` → `6:15–6:20/km`; progressione finale se FC/tecnica pulite; base Fase 2 apr–mag verso `6:00/km`) + `5'` defat |

---

## 4b. Piano Team Volpe Ciclo 2 (`VOLPE_2`, W1–W8 — 4 Gen – 28 Feb 2027)

16 sedute totali con alternanza **CARICO** (W1/3/5/7: salite `≤50 m` + `200/150 m`) / **SCARICO** (W2/4/6/8: traino camminata pesante + sprint `30 m` + `200/150 m`).

- **Protocollo comune**:
  - **Riscaldamento** (ogni seduta): Fase 1 jogging progressivo `8–10'` (da molto facile a medio) + Fasi 2–10 su tasto `LAP` (circonduzioni articolari `1×10`/distretto, leg swings A/P e laterali `2×10`/gamba, walking lunges `2×12` tot, glute bridge bilaterale `2×15`, high knees run `2×20 m`, skip basso `2×30 m`, progressioni `4×60 m` 60–80%, strides controllate `2×80 m` non massimali).
  - **Defaticamento**: `8–10'` corsa molto blanda o camminata + mobilità leggera; annotare RPE complessivo (più tempi/qualità tecnica salite o tempi `200/150 m` o carico slitta/superficie).
- **Clearance & Regole Tecniche**:
  - **Seduta A — Salite (W1/3/5/7)**: modalità `cardio_training` + **Tasto `LAP`** (zero impatto VO2 Max corsa). Pendenza costante, falcata efficace, busto stabile, non sprintare (`RPE 6–7/10`). Stop se la tecnica decade o dolore `> 2/10`.
  - **Seduta A — Traino + Sprint (W2/4/6/8)**: modalità `strength_training` + **Tasto `LAP`** (`SLED:FORWARD_DRAG` con `sets` contatore prove). Carico slitta **individualizzato** (nessuna `% PC` fissa; annotare carico, superficie e RPE; lieve aumento possibile solo in W6 se postura/passo puliti, mai più ripetizioni). **Sprint liberi `30 m`** in **blocco separato** dopo transizione di `4'–5'`, `95–100%` solo se tecnicamente pulito.
  - **Seduta B — Aerobica `200 m + 150 m` (W1–W8)**: modalità `running` con unità **`meter`** (`preferredEndConditionUnit = meter`), ordine fisso **prima `200 m`, poi `150 m`** (~65–75% vel. rif., evitare massimali). Su Garmin è impostato un **target passo stretto di `10 s/km`** (CARICO W1/3/5/7: `200 m @ 3:00–3:10/km`, `150 m @ 2:55–3:05/km`; SCARICO W2/4/6/8: `200 m @ 3:15–3:25/km`, `150 m @ 3:10–3:20/km`) per prevenire partenze troppo rapide e cali finali. (`CORSA_10K` mantiene i lunghi Z2 a Zona FC.) Confrontare sempre prima e ultima ripetuta per monitorare eventuali cali.
  - **Semaforo HRV**: in 🟡 Giallo ridurre volume o togliere intensità massimale sugli sprint `30 m`; in 🔴 Rosso o dolore `> 2/10`, stop seduta.

| Sett. | Date | Fase | Martedì — Seduta A (`VOLPE_2_A`) | Giovedì — Seduta B (`VOLPE_2_B`) |
| :--- | :--- | :--- | :--- | :--- |
| **W1** | 4 – 10 gen | **CARICO** | Salita `3×4×50 m` (`600 m` tot) · RPE `6–7/10` · rec `30–40"` / `3'` tra serie | `4×200 m + 4×150 m` (`1.400 m`) · RPE `5–6/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W2** | 11 – 17 gen | **SCARICO** | Traino `3×15 m` (`45 m`, RPE `7–8/10`) + **trans. `4'–5'`** + Sprint `3×30 m` (`90 m`, 95–100% pulito) · rec `2'30"–3'` / `3'–4'` | `2×200 m + 4×150 m` (`1.000 m`) · RPE `5/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W3** | 18 – 24 gen | **CARICO** | Salita `3×5×50 m` (`750 m` tot) · RPE `6–7/10` · rec `30–40"` / `3'` tra serie | `4×200 m + 5×150 m` (`1.550 m`) · RPE `5–6/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W4** | 25 – 31 gen | **SCARICO** | Traino `3×15 m` (`45 m`, RPE `7–8/10`) + **trans. `4'–5'`** + Sprint `3×30 m` (`90 m`, 95–100% pulito) · rec `2'30"–3'` / `3'–4'` | `4×200 m + 2×150 m` (`1.100 m`) · RPE `5/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W5** | 1 – 7 feb | **CARICO** | Salita `4×4×50 m` (`800 m` tot) · RPE `6–7/10` · rec `30–40"` / `3'` tra serie | `6×200 m + 3×150 m` (`1.650 m`) · RPE `5–6/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W6** | 8 – 14 feb | **SCARICO** | Traino `3×15 m` (`45 m`, RPE `7–8/10`, lieve carico solo se pulito) + **trans. `4'–5'`** + Sprint `3×30 m` (`90 m`) · rec `2'30"–3'` / `3'–4'` | `2×200 m + 5×150 m` (`1.150 m`) · RPE `5/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W7** | 15 – 21 feb | **CARICO** | Salita `4×5×50 m` (`1.000 m` tot, max volume) · RPE `6–7/10` · rec `30–40"` / `3'` tra serie | `5×200 m + 5×150 m` (`1.750 m`, max volume) · RPE `5–6/10` · rec `45–60"` / `2'–3'` tra blocchi |
| **W8** | 22 – 28 feb | **SCARICO** | Traino `2×15 m` (`30 m`, RPE `7/10`) + **trans. `4'–5'`** + Sprint `2×30 m` (`60 m`, veloce e rilassato) · rec `2'30"–3'` / `3'–4'` | `3×200 m + 4×150 m` (`1.200 m`) · RPE `5/10` · rec `45–60"` / `2'–3'` tra blocchi |

---

## 5. Protocolli di Adattamento Live in Chat

1. **Pioggia / Maltempo**:
   - **Opzione A (preferita)**: Tapis roulant (inclinazione `1%`) con identica durata e target FC/RPE (su tapis roulant curvo o motorizzato i battiti spesso salgono di più per il caldo: usa il Talk Test).
   - **Opzione B (impatto zero)**: Cyclette o Ellittica in Z2 per `durata × 1.2` (solo se caviglia 100% indolore).
2. **Viaggi / Sci / Giorni Extra Faticosi**:
   - Attività come sci, trekking in salita o lunghe camminate intense contano come carico gambe: scala la corsa successiva al regime **🟡 Giallo** o **🔴 Rosso** e inserisci 48h di scarico prima di riprendere lavori di qualità.
3. **Seduta Saltata o Spostamenti di Calendario**:
   - **Mai recuperare accumulando**: da W2 `CORSA_10K` ha solo la **Domenica** e Martedì/Giovedì appartengono a **Volpe 2** (W2–W9). Se salta una seduta, non recuperarla il giorno dopo e non accorpare mai corsa + palestra; sposta solo se resta garantito il **Sabato di riposo assoluto** (48h pre-lungo).
4. **Verifica Zone FC e "Cadence Lock"**:
   - Usa sempre la triangolazione **FC Garmin + RPE (scala 1–10) + Talk Test** (in Z2 devi poter pronunciare frasi intere senza affanno; ~RPE 4–5).
   - Se la FC al polso schizza improvvisamente a `175–185 bpm` nei primi minuti a ritmo lento mentre il respiro è facile, segnala possibile *cadence lock* o deriva termica e guida l'utente sul Talk Test.
5. **Uso di `@YouTube` ("Esco a Correre" di Simone Luciani)**:
   - Usalo su richiesta tecnica specifica (cadenza ideale `165–175 spm`, postura, gestione respirazione, *durability* nei lunghi), integrandolo con i dati Garmin reali senza mai forzare i volumi o ignorare il semaforo HRV/infortuni.

---

## 6. Checkpoint di Fine Mesociclo & Passaggio ad Antigravity

- **Promemoria automatico**: quando `weekly_plan_state` in `garmin_coach_briefing.json` entra nelle settimane di checkpoint:
  - **W5 (CP1)**: fine M1 (`CORSA_10K` `40'` Z2 vs W1 + tolleranza iniziale Volpe 2 W1–W4, su Volpe 2 W4 SCARICO).
  - **W9 (CP2)**: fine M2 / doppio scarico sistemico (`CORSA_10K` `45'` Z2 su Volpe 2 W8 SCARICO FINALE → conferma ritmo W10–W13 `~6:15–6:25/km` o ritocco conservativo).
  - **W13 (Test / Checkpoint 10K)**: chiusura Fase 1 e taratura ponte **Fase 2 (aprile–maggio verso `6:00/km`)**.
  Ricorda proattivamente all'utente (1 riga in fondo alla risposta) che è il momento di fare il punto di fine mesociclo con Antigravity.
- **Formato del Mini-Report per Antigravity** (8–10 righe compatte, pronte da copiare su richiesta *"Fammi il report di fine mesociclo per Antigravity"*):
  - **Mesociclo**: settimane coperte `CORSA_10K` + `VOLPE_2` (es. `M1: CORSA_10K W1–W5 / VOLPE_2 W1–W4`)
  - **Adattamenti e aderenza**: sedute svolte/saltate/spostate (`DOM`, Volpe 2 A/B, palestra), tapis roulant, cyclette, sci/viaggi
  - **Sensazioni, RPE e dati tecnici**: facilità Z2, tempi/cali `200/150 m`, carico slitta/superficie, tenuta ritmi W10–W12, eventuali episodi di *cadence lock* o deriva
  - **Stato articolare**: caviglia, ischiocrurali, spalla, colonna (scala `0–10` e note)
  - **Trend semaforo**: prevalenza 🟢/🟡/🔴 nel periodo e cause principali
  - **Proposta per il mesociclo successivo**: confermare piano, ricalibrare target Checkpoint 10K (`~6:15–6:25/km` → ponte Fase 2 `6:00/km`), o scarico extra
  - *Nota*: non duplicare tabelle o elenchi grezzi Garmin (Antigravity legge direttamente Garmin Connect e `garmin_coach_briefing.json`).
