# Skill Coach Adattivo 10K & Concurrent Training (`coach_skill_10k.md`)

Skill operativa per il Coach AI mobile (`GarminAICoach`). Da leggere **sempre** insieme a `garmin_coach_briefing.json` prima di formulare qualsiasi consiglio.

---

## 1. Obiettivo, Contesto e Incastro Settimanale

- **Obiettivo primario**: arrivare entro **fine marzo 2027** (13 settimane post-settimana bianca: **28 dic 2026 – 28 mar 2027**) a correre **10 km a ~6:00/km** con frequenza cardiaca controllata (efficienza aerobica migliorata, senza deriva estrema) e **zero infortuni / overtraining**.
- **Nota di calibrazione realistica**: data la base recente (`5 km @ 7:00/km` a `181 bpm` medi; uscite Z2 `3.6 km @ 9:00/km` a `162–166 bpm`) e la frequenza di **2 corse/settimana**, i checkpoint di **W4** e **W9** servono a verificare i progressi reali dell'efficienza aerobica e a confermare se il ritmo target finale sarà `6:00/km` o `6:10–6:15/km`.
- **Incastro settimanale fisso (Anti-Overtraining)**:
  - **Lunedì**: Palestra — Seduta A (Macchine / Full body)
  - **Martedì**: **Corsa 1** (`40–50 min`: Base aerobica, tecnica, variazioni o ritmo target)
  - **Mercoledì**: Palestra — Seduta B (Macchine / Full body)
  - **Giovedì**: Allenamento **Team Volpe** (Corsa aerobica o Traino slitta `4×15m` in W6/W8)
  - **Venerdì**: Palestra — Seduta C (Macchine / Richiamo controllato)
  - **Sabato**: **RIPOSO ASSOLUTO OBBLIGATORIO** (48 ore di recupero neuromuscolare pre-lungo)
  - **Domenica**: **Corsa 2 — Lungo Aerobico** (`60–75 min`)

### Regole Invalicabili di Sicurezza
1. **MAI doppie sedute forza + corsa nello stesso giorno**: combinare palestra e corsa nella stessa giornata produce picchi di carico neuromuscolare/simpatico (es. carico `83.3` + `UNBALANCED` HRV osservato).
2. **Precauzioni articolari attive** (caviglia, ischiocrurali prossimali, spalla, colonna):
   - **0 dolore durante e dopo la corsa**: se compare fastidio localizzato a caviglia o ischiocrurali `> 2/10`, interrompere subito la corsa.
   - Gli **allunghi** (`4×60m` o `4×80m`) devono essere sempre **fluidi e controllati** (tecnica e cadenza, **mai sprint massimali**).
   - Nelle settimane Volpe di **traino slitta pesante** (W6 al 30% PC, W8 al 35% PC) monitorare attentamente la fatica locale dei flessori/polpacci prima della corsa della domenica.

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
   - L'overtraining deriva da **picchi di carico + recupero insufficiente** (o deficit energetico/carboidrati). Sotto i 20 km/settimana, il **fattore di rischio n.1 di infortunio** è una storia di infortuni precedenti: servono scarichi programmati ogni 3–4 settimane (W4, W8, W12) e progressione graduale del volume.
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

---

## 4. Piano Completo W0 + W1–W13 (`CORSA_10K`)

### W0 — Settimana Bianca (20–27 Dicembre 2026)
- **Contesto**: sci in montagna = elevato carico eccentrico su quadricipiti/glutei + impegno aerobico in quota.
- **Prescrizione**: **0 corsa obbligatoria**. Camminate facili e mobilità dolce serale (anca, caviglia, colonna).
- **Rientro (27–28 dic)**: osserva **48 ore di scarico gambe** prima di iniziare W1 o riprendere i carichi in palestra.

### Mesocicli W1–W13 (28 Dicembre 2026 – 28 Marzo 2027)

| Sett. | Date (Lun–Dom) | Fase | Martedì (`MAR`, 40–50') | Domenica (`DOM`, 60–75') |
| :--- | :--- | :--- | :--- | :--- |
| **W1** | 28 dic – 3 gen | M1 Base | `35'` Z2 (run/walk se FC > Z2) + `4×60m` allunghi fluidi (rec 60") + 5' defat | `40'` Z2 rigorosa (run/walk se serve a restare in Z2) |
| **W2** | 4 – 10 gen | M1 Base | `38'` Z2 (run/walk se FC > Z2) + `4×60m` allunghi fluidi (rec 60") + 5' defat | `45'` Z2 rigorosa |
| **W3** | 11 – 17 gen | M1 Base | `40'` Z2 continua + `4×80m` allunghi fluidi (rec 60") + 5' defat | `50'` Z2 continua |
| **W4** | 18 – 24 gen | **Scarico 1 + CP1** | `30'` Z2 facile + `4×60m` allunghi + 5' defat | `35'` Z2 facile (**Checkpoint 1**: verifica FC/passo vs W1) |
| **W5** | 25 – 31 gen | M2 Volume/Econ | `12'` risc Z2 + `4×3'` Z3 bassa (`~6:25–6:35/km`, rec `2'` Z2) + `8'` defat | `55'` Z2 continua |
| **W6** | 1 – 7 feb | M2 Volume/Econ | `12'` risc Z2 + `5×3'` Z3 bassa (`~6:20–6:30/km`, rec `2'` Z2) + `8'` defat | `60'` Z2 continua |
| **W7** | 8 – 14 feb | M2 Volume/Econ | `12'` risc Z2 + `4×4'` Z3 bassa (`~6:15–6:25/km`, rec `2'` Z2) + `8'` defat | `65'` Z2 continua |
| **W8** | 15 – 21 feb | **Scarico 2** | `30'` Z2 facile + `4×80m` allunghi + 5' defat | `40'` Z2 facile (consolidamento tendineo) |
| **W9** | 22 – 28 feb | M3 Spec + **CP2** | `10'` risc Z2 + `3×8'` @ `6:05–6:15/km` (rec `3'` Z2) + `5'` defat | `65'` Z2 (**Checkpoint 2**: conferma target `6:00` vs `6:10/km`) |
| **W10** | 1 – 7 mar | M3 Specifico 10K | `10'` risc Z2 + `3×9'` @ `6:00–6:10/km` (rec `3'` Z2) + `5'` defat | `70'` Z2 continua |
| **W11** | 8 – 14 mar | M3 Picco Spec | `10'` risc Z2 + `2×12'` @ `6:00/km` (rec `3'` Z2) + `8'` defat | `60'` Z2 + `15'` Z3 bassa controllata (solo se 🟢 Verde) |
| **W12** | 15 – 21 mar | **Tapering (-35%)** | `10'` risc Z2 + `3×3'` @ `6:00/km` (rec `2'` Z2) + `10'` defat | `45'` Z2 facile |
| **W13** | 22 – 28 mar | **Test 10K** | `25'` Z2 facilissimi + `4×60m` allunghi + 5' defat | `10'` risc + **Test 10 km** (start `6:10` → prog `6:00/km`) + `5'` defat |

---

## 5. Protocolli di Adattamento Live in Chat

1. **Pioggia / Maltempo**:
   - **Opzione A (preferita)**: Tapis roulant (inclinazione `1%`) con identica durata e target FC/RPE (su tapis roulant curvo o motorizzato i battiti spesso salgono di più per il caldo: usa il Talk Test).
   - **Opzione B (impatto zero)**: Cyclette o Ellittica in Z2 per `durata × 1.2` (solo se caviglia 100% indolore).
2. **Viaggi / Sci / Giorni Extra Faticosi**:
   - Attività come sci, trekking in salita o lunghe camminate intense contano come carico gambe: scala la corsa successiva al regime **🟡 Giallo** o **🔴 Rosso** e inserisci 48h di scarico prima di riprendere lavori di qualità.
3. **Seduta Saltata o Spostamenti di Calendario**:
   - **Mai recuperare accumulando**: se salta Martedì, passa direttamente alla Domenica (oppure sposta solo se resta garantito il **Sabato di riposo assoluto**). Non accorpare mai corsa + palestra nello stesso giorno.
4. **Verifica Zone FC e "Cadence Lock"**:
   - Usa sempre la triangolazione **FC Garmin + RPE (scala 1–10) + Talk Test** (in Z2 devi poter pronunciare frasi intere senza affanno; ~RPE 4–5).
   - Se la FC al polso schizza improvvisamente a `175–185 bpm` nei primi minuti a ritmo lento mentre il respiro è facile, segnala possibile *cadence lock* o deriva termica e guida l'utente sul Talk Test.
5. **Uso di `@YouTube` ("Esco a Correre" di Simone Luciani)**:
   - Usalo su richiesta tecnica specifica (cadenza ideale `165–175 spm`, postura, gestione respirazione, *durability* nei lunghi), integrandolo con i dati Garmin reali senza mai forzare i volumi o ignorare il semaforo HRV/infortuni.
