# Importazione di movimenti economici e assegnazioni dell'inventario

Aggiunge tre sezioni all'[Onboarding guidato e importazione iniziale del tenant](tenant-onboarding-import-spec.md): movimenti economici storici, trasferimenti tra conti e assegnazioni dell'inventario in corso. Formati, flusso, validazione a livelli, staging, saga con Keycloak, idempotenza, retention e ruoli restano quelli della specifica di base; le regole dei dati sono quelle della [Gestione economica](financial-management-spec.md) e della [Gestione inventario](inventory-management-spec.md).

## Stato del documento

ID catalogo: `tenant-onboarding-movements-assignments`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

La prima versione dell'importazione esclude movimenti ordinari, trasferimenti e assegnazioni, e li elenca tra le evoluzioni compatibili. Un'associazione che passa da Excel o da un altro gestionale deve quindi:

- inserire a mano lo storico economico, oppure rinunciare a consultarlo;
- ricreare una per una le assegnazioni del materiale già affidato ai soci.

Nel codice attuale:

- `OnboardingDomainApplicationService` scrive tramite i repository in una sola transazione. Non invia notifiche di dominio e non passa da `FinanceService` né da `InventoryService`.
- `FinanceService.createMovement` ricalcola le aperture degli esercizi successivi (`recalculateFollowingYears`). L'importazione dei saldi iniziali non lo fa, a differenza della creazione di un conto con saldo iniziale.
- `financial_movement.request_key` è un UUID univoco su tutte le righe, eliminate comprese.
- `InventoryService.createAssignment` imposta sempre `assigned_at` all'istante corrente. Crea la revisione 1 senza decisione: la presa visione dell'assegnatario resta da raccogliere.
- Il salvataggio di una revisione con `InventoryAssignmentRevisionRepository.save` pubblica sempre la notifica «Inventario: presa visione richiesta», anche senza un utente autenticato. `saveAll` non è intercettato.
- Non esiste un'assegnazione «storica» o già accettata. Una decisione può nascere solo da un comando dell'assegnatario autenticato.

## Obiettivo

Permettere, con la stessa procedura guidata, di importare:

1. i movimenti economici ordinari degli anni passati e di quello in corso;
2. i trasferimenti tra conti;
3. le assegnazioni del materiale ancora in carico ai soci.

L'importazione resta additiva, validata per intero prima di scrivere, applicata in un solo commit e ripetibile senza duplicati.

## Principi

- **Nessuna attestazione per conto d'altri.** Un'assegnazione importata non ha la presa visione: il socio la conferma nell'applicazione. Taurus non crea decisioni, firme o conferme che la persona non ha dato.
- **I saldi restano coerenti.** Dopo il commit le aperture degli esercizi successivi sono ricalcolate con la stessa regola della gestione economica.
- **Ripetibile per riferimento.** Il `riferimento` di ogni riga diventa una chiave stabile: lo stesso file, o un file che lo contiene in parte, non crea doppioni.
- **Provenienza visibile.** Movimenti e assegnazioni importati conservano il job di origine, per filtrarli e per un futuro annullamento.

## Fuori scope

- Allegati dei movimenti.
- Collegamento dei movimenti agli eventi: gli eventi non sono importabili. Il collegamento si fa poi dalla gestione economica.
- Assegnazioni già riconsegnate o annullate, riconsegne parziali, rinnovi.
- Collegamento delle assegnazioni importate a un foglio di affidamento, firme e prese visione.
- Annullamento di un'importazione applicata.
- Modifica o eliminazione di movimenti e assegnazioni esistenti.

## Decisioni

| Aspetto | Decisione |
| --- | --- |
| Presa visione | Ogni assegnazione importata attende la presa visione del socio, anche quando l'associazione ha un foglio firmato su carta |
| Conti archiviati | Un conto archiviato blocca i movimenti e i trasferimenti che lo usano (`ACCOUNT_ARCHIVED`): va riattivato prima dell'importazione |
| Saldi iniziali ripetuti | In una seconda importazione, un saldo iniziale uguale a quello già registrato viene saltato; uno diverso resta un errore |

## Nuove sezioni

`OnboardingSection` riceve tre valori, applicati in quest'ordine dentro la sequenza esistente:

| Ordine | Sezione | Foglio | Funzionalità richiesta |
| ---: | --- | --- | --- |
| 1 | `INSTRUMENTS` | `Strumenti` | — |
| 2 | `USERS` | `Utenti` | — |
| 3 | `INVENTORY` | `Inventario` | `INVENTORY` |
| 4 | `ASSIGNMENTS` | `Assegnazioni` | `INVENTORY` |
| 5 | `CATEGORIES` | `Categorie` | `FINANCE` |
| 6 | `ACCOUNTS` | `Conti` | `FINANCE` |
| 7 | `OPENING_BALANCES` | `Saldi iniziali` | `FINANCE` |
| 8 | `MOVEMENTS` | `Movimenti` | `FINANCE` |
| 9 | `TRANSFERS` | `Trasferimenti` | `FINANCE` |

Le tre sezioni hanno il proprio CSV e il proprio foglio nel workbook. Le dipendenze seguono la regola esistente: nel workbook una riga può riferirsi a righe di altre sezioni dello stesso file, mentre un CSV può riferirsi soltanto a dati già presenti nel tenant.

`validateRequired`, `key` e `keyColumn` di `OnboardingValidationService` usano switch esaustivi su `OnboardingSection`: ogni nuova sezione va gestita in tutti. Anche `example()` e `addValidations()` di `OnboardingTemplateService`, le etichette del frontend e l'elenco delle sezioni in `onboarding.component.ts` vanno estesi.

### Versione del template

La versione resta `1`. I nuovi fogli sono aggiunte: i fogli esistenti non cambiano, e un workbook preparato prima senza i nuovi fogli resta valido finché non si selezionano le nuove sezioni. Un foglio nuovo selezionato e assente produce il `SHEET_REQUIRED` già esistente.

## Colonne dei template

### `Movimenti`

| Colonna | Obbligatoria | Regola |
| --- | ---: | --- |
| `riferimento` | sì | chiave del movimento, univoca nel file, massimo 64 caratteri |
| `data` | sì | data contabile ISO `YYYY-MM-DD` |
| `data_valuta` | no | data ISO |
| `conto` | sì | riferimento del foglio `Conti` oppure nome univoco di un conto attivo |
| `direzione` | sì | `INCOME` oppure `EXPENSE` |
| `importo` | sì | numero positivo con al più quattro decimali, nella valuta del conto |
| `categoria` | no | nome di una categoria del foglio `Categorie` o di una categoria attiva |
| `descrizione` | sì | massimo 4000 caratteri |
| `controparte` | no | massimo 500 caratteri |
| `riferimento_documento` | no | massimo 255 caratteri |
| `note` | no | testo libero nei limiti applicativi |
| `riconciliato` | no | `SI` o `NO`, predefinito `NO` |
| `riferimento_riconciliazione` | no | massimo 255 caratteri |

Non c'è una colonna della valuta: come nei movimenti inseriti a mano, la valuta è quella del conto.

### `Trasferimenti`

| Colonna | Obbligatoria | Regola |
| --- | ---: | --- |
| `riferimento` | sì | chiave del trasferimento, univoca nel file, massimo 64 caratteri |
| `data` | sì | data ISO |
| `conto_origine` | sì | come `conto` dei movimenti |
| `conto_destinazione` | sì | come `conto` dei movimenti, diverso dall'origine |
| `importo` | sì | numero positivo con al più quattro decimali |
| `descrizione` | sì | massimo 4000 caratteri |
| `note` | no | testo libero nei limiti applicativi |

### `Assegnazioni`

| Colonna | Obbligatoria | Regola |
| --- | ---: | --- |
| `riferimento` | sì | chiave dell'assegnazione, univoca nel file, massimo 64 caratteri |
| `numero_inventario` | sì | oggetto del foglio `Inventario` o già presente nel tenant |
| `utente` | sì | e-mail di un utente del foglio `Utenti` o già presente nel tenant |
| `quantita` | sì | intero maggiore di zero |
| `data_consegna` | sì | data ISO, non futura |
| `scadenza` | no | data ISO, non precedente a `data_consegna` |
| `descrizione` | no | testo libero nei limiti applicativi |
| `accessori` | no | massimo 500 caratteri |

## Regole delle sezioni

### Riferimenti e ripetizione

Il `riferimento` diventa una chiave persistita, diversamente da quello di strumenti e conti, che resta locale al file:

- per movimenti e trasferimenti, `request_key` è un UUID di versione 5 calcolato dal riferimento normalizzato con uno spazio dei nomi fisso per sezione. Per i trasferimenti è salvato sulla gamba in uscita, come in `FinanceService.createTransfer`;
- per le assegnazioni, la nuova colonna `inventory_assignment.import_key` con la stessa regola e uno spazio dei nomi distinto.

Alla validazione:

| Caso | Esito |
| --- | --- |
| chiave assente nel tenant | la riga viene creata |
| chiave presente con gli stessi dati | la riga viene saltata con `EXISTING_RECORD_WILL_BE_SKIPPED` |
| chiave presente con dati diversi | errore `CONFLICT_EXISTING_RECORD` |
| chiave di una riga eliminata logicamente | errore `IMPORT_KEY_DELETED`: il riferimento non può essere riusato |
| riferimento duplicato nel file | errore `DUPLICATE_IN_FILE` |

«Stessi dati» significa: per i movimenti conto, data, direzione, importo e descrizione; per i trasferimenti conti, data e importo; per le assegnazioni oggetto, utente, quantità e data di consegna.

La stessa logica vale per i saldi iniziali, che non hanno un riferimento persistito. Un saldo iniziale uguale a quello già registrato per il conto (`initial_balance = true`, stessa data, stessa direzione e stesso importo) viene saltato con `EXISTING_RECORD_WILL_BE_SKIPPED`. Un saldo diverso, oppure un conto con movimenti ma senza saldo iniziale, resta l'errore `OPENING_BALANCE_NOT_ALLOWED`.

Grazie a questa regola uno storico troppo lungo per un solo file (5.000 righe) si importa in più job, e un file corretto dopo un errore si può caricare di nuovo per intero.

### Movimenti

- Il conto deve essere attivo, oppure creato nello stesso job. Un conto archiviato produce `ACCOUNT_ARCHIVED`: va riattivato prima, come per un movimento inserito a mano.
- La categoria, se indicata, deve essere attiva (`CATEGORY_ARCHIVED`) e con direzione compatibile: `BOTH` o uguale a quella del movimento (`CATEGORY_DIRECTION_MISMATCH`).
- La data determina l'esercizio, creato se assente, con la stessa regola di `FinanceService.ensureYear`. Lo stato dell'esercizio non limita l'importazione, come per i movimenti inseriti a mano.
- Una data precedente al saldo iniziale del conto (`initial_balance = true`), già presente o importato nello stesso job, è un errore (`MOVEMENT_BEFORE_OPENING`). Il saldo iniziale è già il saldo a quella data. I movimenti precedenti dello stesso esercizio sarebbero quindi contati due volte nel saldo di fine anno. Quelli degli esercizi precedenti non arriverebbero ai saldi successivi, perché `recalculateOpening` non ricalcola quell'apertura. Chi ha lo storico completo importa il saldo iniziale alla data del primo movimento.
- Una data futura produce l'avviso `MOVEMENT_FUTURE_DATE`.
- Un conto esistente che ha già movimenti produce un solo avviso per conto (`ACCOUNT_HAS_MOVEMENTS`): l'importazione cambia saldi che l'associazione può aver già verificato.
- `riconciliato = SI` registra la riconciliazione con l'autore dell'applicazione e l'istante del commit, perché la data originale della verifica non è nota.
- I movimenti creati hanno natura `ORDINARY`, valuta del conto e `event_id` vuoto.

### Trasferimenti

- I due conti devono essere diversi (`TRANSFER_SAME_ACCOUNT`), attivi o creati nello stesso job, con la stessa valuta (`TRANSFER_CURRENCY_MISMATCH`).
- La regola sulla data precedente al saldo iniziale vale per entrambi i conti.
- Ogni riga crea le due gambe `EXPENSE` e `INCOME` con natura `TRANSFER` e lo stesso `transfer_group`, come `FinanceService.createTransfer`.

### Riporti annuali

Nella stessa transazione del commit, dopo movimenti e trasferimenti, le aperture degli esercizi successivi sono ricalcolate a partire dal primo anno toccato dal job: saldi iniziali, movimenti o trasferimenti.

Il ricalcolo usa la stessa logica di `FinanceService.recalculateFollowingYears`, estratta in un componente che l'aspetto delle notifiche non intercetta, così non nascono notifiche di riporto. Non si duplica il calcolo nel servizio dell'onboarding.

La regola corregge anche i saldi iniziali importati con una data in un anno che ha già esercizi successivi: oggi quegli esercizi restano senza la relativa apertura.

### Assegnazioni

- L'oggetto deve esistere nel tenant o nello stesso file. Un oggetto cancellato produce `REFERENCE_NOT_FOUND`.
- L'utente è individuato dall'e-mail normalizzata, come nella sezione `Utenti`: un utente del file con esito «saltato» usa l'utente esistente. Un utente non attivo produce l'avviso `USER_INACTIVE`.
- Per ogni oggetto, la somma delle quantità importate più quelle già in carico non può superare la quantità totale (`QUANTITY_UNAVAILABLE`). La regola è la stessa di `createAssignment` (quantità totale meno somma dei residui delle assegnazioni `ACTIVE` e `PARTIALLY_RETURNED`) e si ricontrolla nel preflight.
- Un oggetto con un guasto `UNSAFE` aperto produce l'avviso `ITEM_UNSAFE_ISSUE`. Non è un errore: il materiale è già presso il socio, e l'importazione registra la situazione reale.
- Una scadenza già passata produce l'avviso `ASSIGNMENT_EXPIRED`: dal giorno dopo lo scheduler delle scadenze avviserà il socio.
- Le assegnazioni importate non sono collegate a un foglio di affidamento, anche se l'utente ne ha uno emesso, e non sono validate contro le durate del comodato. È la regola già scritta per le assegnazioni esistenti nella [specifica dei fogli](inventory-loan-sheet-spec.md). Con la funzionalità `INVENTORY_LOAN_SHEET` attiva, l'avviso `ASSIGNMENT_NOT_IN_LOAN_SHEET` lo ricorda. In seguito l'amministratore può collegarle come variazione, oppure ritrovarle nella proposta della prossima emissione. Se finiscono in un foglio con firma elettronica, la firma attende la loro presa visione (`409 signature.act.acknowledgmentsPending`), come per ogni altra assegnazione.

Ogni assegnazione importata:

- ha stato `ACTIVE`, quantità riconsegnata zero e `assigned_at` uguale all'inizio di `data_consegna` nel fuso del tenant;
- ha `origin = IMPORT` e `import_job_id` del job;
- ha la revisione 1 con il nuovo motivo `IMPORTED` e nessuna decisione.

La presa visione resta quindi da raccogliere: il socio vede l'assegnazione nella propria vista e la accetta o la rifiuta. La dashboard conta queste assegnazioni nelle voci di presa visione esistenti.

## Notifiche

- Nessuna notifica per riga. Le revisioni sono salvate con `saveAll`, che l'aspetto non intercetta, e un test verifica che non nasca nessuna notifica «presa visione richiesta» durante il commit.
- La notifica di riepilogo `IMPORT_COMPLETED` aggiunge i conteggi delle nuove sezioni, sempre senza dati personali.
- Con l'opzione **Avvisa i soci delle assegnazioni da prendere in visione**, selezionata per impostazione predefinita, la fase D accoda una notifica per ogni assegnatario: «Inventario: assegnazioni da prendere in visione» · «Ti sono state registrate 3 assegnazioni da prendere in visione.» La chiave `onboarding:{jobId}:ASSIGNMENTS_REVIEW:{userId}` evita duplicati in una ripresa. Un errore della notifica non cambia l'esito del job.

## Anteprima dell'impatto

Il passo **Controlla** aggiunge, per le nuove sezioni, un riepilogo letto da `GET /api/onboarding/imports/{id}/impact`:

- **per conto**: saldo attuale, entrate e uscite importate, saldo risultante a oggi, numero di movimenti per esercizio;
- **per oggetto**: quantità totale, in carico prima e dopo l'importazione.

Il riepilogo è calcolato dalle righe di staging e dai dati correnti, senza scritture, con `Cache-Control: no-store`. Serve a rendere evidente l'effetto di un'operazione che la modalità additiva non permette di annullare. Il comando **Avvia importazione** mostra il numero di movimenti, trasferimenti e assegnazioni che verranno creati.

## Codici dei problemi

| Codice | Severità | Sezione |
| --- | --- | --- |
| `IMPORT_KEY_DELETED` | errore | movimenti, trasferimenti, assegnazioni |
| `ACCOUNT_ARCHIVED` | errore | movimenti, trasferimenti |
| `CATEGORY_ARCHIVED` | errore | movimenti |
| `CATEGORY_DIRECTION_MISMATCH` | errore | movimenti |
| `MOVEMENT_BEFORE_OPENING` | errore | movimenti, trasferimenti |
| `MOVEMENT_FUTURE_DATE` | avviso | movimenti, trasferimenti |
| `ACCOUNT_HAS_MOVEMENTS` | avviso | movimenti, trasferimenti |
| `TRANSFER_SAME_ACCOUNT` | errore | trasferimenti |
| `TRANSFER_CURRENCY_MISMATCH` | errore | trasferimenti |
| `QUANTITY_UNAVAILABLE` | errore | assegnazioni |
| `USER_INACTIVE` | avviso | assegnazioni |
| `ITEM_UNSAFE_ISSUE` | avviso | assegnazioni |
| `ASSIGNMENT_EXPIRED` | avviso | assegnazioni |
| `ASSIGNMENT_NOT_IN_LOAN_SHEET` | avviso | assegnazioni |
| `ASSIGNMENT_DATE_INVALID` | errore | assegnazioni: consegna futura o scadenza precedente alla consegna |

Restano validi i codici esistenti: `VALUE_*`, `REFERENCE_NOT_FOUND`, `DUPLICATE_IN_FILE`, `CONFLICT_EXISTING_RECORD`, `EXISTING_RECORD_WILL_BE_SKIPPED`. Ogni nuovo codice ha l'etichetta italiana in `issueLabels` e, se utile, un suggerimento.

I codici sono stringhe nel servizio, come quelli esistenti. Questa specifica raccomanda di raccoglierli in costanti condivise da validazione, rapporto e test, senza cambiarne i valori.

## Commit applicativo

La fase C della specifica di base diventa:

1. strumenti;
2. identità, membership e `app_user`;
3. inventario;
4. assegnazioni, con lock pessimista sugli oggetti coinvolti e nuovo controllo delle quantità;
5. categorie;
6. conti;
7. esercizi e saldi iniziali;
8. movimenti;
9. trasferimenti;
10. ricalcolo delle aperture degli esercizi successivi.

Un errore in qualunque passo annulla l'intera transazione e avvia la compensazione delle identità, come oggi. Il preflight del livello 5 ripete anche i controlli dinamici delle nuove sezioni:

- chiavi già usate;
- conti e categorie archiviati nel frattempo;
- quantità disponibili.

Tutte le righe create hanno come autore il subject che ha avviato l'applicazione.

## Modello dati

Migrazione tenant `yyyyMMddHHmmss_onboarding_movements_assignments.xml`, inclusa in `tenant-master.xml`:

| Tabella | Modifica |
| --- | --- |
| `financial_movement` | `import_job_id BIGINT` facoltativo, senza chiave esterna perché la retention elimina i job dopo un anno; indice parziale sulle righe valorizzate |
| `inventory_assignment` | `origin VARCHAR(16)` non nullo, predefinito `MANUAL`, con `IMPORT`; `import_key UUID` con indice univoco parziale sulle righe valorizzate; `import_job_id BIGINT` facoltativo |
| `inventory_assignment_revision` | nessuna: il nuovo valore `IMPORTED` di `InventoryRevisionReason` non ha vincoli di controllo da aggiornare |
| `onboarding_import_job` | `notify_assignees BOOLEAN`, l'opzione scelta all'applicazione |

Le righe esistenti ricevono `origin = MANUAL`. Nessun backfill di `import_job_id`.

Le colonne di provenienza non cambiano il comportamento dei domini. Servono a:

- filtrare movimenti e assegnazioni importati;
- mostrare l'etichetta «Importata» nella scheda dell'assegnazione;
- un futuro annullamento.

## API

Le API restano quelle dell'importazione, con:

- `selectedSections` e `csvSection` che accettano `MOVEMENTS`, `TRANSFERS` e `ASSIGNMENTS`;
- `GET /api/onboarding/templates/csv?section=MOVEMENTS|TRANSFERS|ASSIGNMENTS`;
- `GET /api/onboarding/imports/{id}/impact`;
- il corpo di `apply` con `notifyAssignees`.

```json
{
  "warningsAccepted": true,
  "sendSetupEmails": true,
  "notifyAssignees": true
}
```

Autorizzazioni, tenant attivo e funzionalità `ONBOARDING_IMPORT` sono invariati. La funzionalità di ciascuna sezione è verificata al caricamento, al template e al preflight, come per le sezioni esistenti.

## Interfaccia

- Il passo **Prepara** elenca le nuove sezioni disponibili, con il loro CSV.
- Il foglio `Istruzioni` spiega le nuove regole:
  - riferimenti stabili e ripetizione;
  - presa visione da raccogliere;
  - nessun foglio di affidamento;
  - ricalcolo dei riporti.
- Il passo **Controlla** mostra il riepilogo dell'impatto prima dell'elenco delle righe.
- Il passo **Conferma** mostra l'opzione sull'avviso agli assegnatari, disponibile solo con righe di assegnazione.
- L'esito collega la gestione economica filtrata sul job e la vista amministrativa dell'inventario con le prese visione in attesa.
- Nella gestione economica e nell'inventario, i movimenti e le assegnazioni importati si filtrano per provenienza; l'assegnazione mostra «Importata il gg/mm/aaaa».

## Sicurezza e privacy

- Controparti, descrizioni e note sono testo non fidato: neutralizzate nel rapporto contro la formula injection, come le colonne esistenti, e mai scritte nei log.
- Le e-mail della colonna `utente` sono dati personali dello staging e seguono la sua retention.
- La notifica agli assegnatari non nomina oggetti né quantità: rimanda alla vista personale.

## Prestazioni

- Validazione di 5.000 righe di movimenti entro gli obiettivi della specifica di base: le chiavi esistenti, le categorie, i conti e i residui si leggono con un numero fisso di query, non per riga.
- Il commit inserisce per insiemi.
- Il ricalcolo delle aperture fa una lettura per conto ed esercizio. Oggi `FinanceService.balance` carica tutti i movimenti dell'anno e filtra il conto in memoria. Il componente estratto deve sommare per conto in SQL, altrimenti il costo cresce con il prodotto fra conti e movimenti dell'esercizio.
- `OnboardingImportIT` misura un'importazione di 5.000 movimenti su tre esercizi.

## Strategia di test

### Backend

- `OnboardingValidationServiceTest`:
  - ogni nuova colonna e ogni nuovo codice;
  - riferimenti tra fogli e verso dati esistenti;
  - chiavi già usate con dati uguali, diversi o eliminate;
  - data precedente al saldo iniziale;
  - quantità oltre la disponibilità, anche sommando più righe;
  - saldo iniziale uguale a quello registrato saltato, diverso in errore;
  - utente saltato che usa l'utente esistente.
- `OnboardingDomainApplicationServiceTest`:
  - ordine di applicazione;
  - gambe dei trasferimenti;
  - `assigned_at` dalla data di consegna;
  - revisione `IMPORTED` senza decisione;
  - nessun collegamento a fogli;
  - provenienza valorizzata.
- `OnboardingImportIT`:
  - saldi e aperture degli esercizi successivi uguali a quelli ottenuti inserendo gli stessi movimenti con `FinanceService`;
  - correzione dell'apertura mancante per un saldo iniziale in un anno con esercizi successivi;
  - seconda importazione dello stesso file, saldi iniziali compresi, senza doppioni né errori;
  - conflitto nato dopo la validazione rilevato dal preflight;
  - nessuna notifica per riga;
  - una notifica per assegnatario con l'opzione attiva e nessuna con l'opzione spenta;
  - isolamento tra tenant;
  - 5.000 movimenti entro i tempi.
- `OnboardingTemplateServiceTest` e `OnboardingReportServiceTest`: nuovi fogli, esempi, convalide e neutralizzazione dei nuovi testi.

### Frontend

`onboarding.component.spec.ts` e `onboarding.service.spec.ts`: nuove sezioni ed etichette, riepilogo dell'impatto, opzione sugli assegnatari, collegamenti dell'esito.

### Collaudo manuale

Le nuove verifiche entrano nel [runbook di test](runbook-test.md) accanto a `ONB-001`…`ONB-016`, perché un'importazione automatica lascerebbe dati non rimovibili:

- importazione di tre anni di movimenti;
- presa visione di un'assegnazione importata da parte del socio;
- seconda importazione dello stesso file.

## Criteri di accettazione

1. Movimenti, trasferimenti e assegnazioni si importano da workbook e da CSV, con le funzionalità richieste.
2. Ogni regola della gestione economica sui movimenti inseriti a mano vale anche per quelli importati.
3. Dopo il commit saldi e aperture coincidono con quelli che si otterrebbero inserendo gli stessi movimenti a mano.
4. Lo stesso riferimento non crea mai due righe, anche in job diversi.
5. Un riferimento di una riga eliminata non viene riusato.
6. Nessuna assegnazione importata ha una presa visione, una firma o un collegamento a un foglio.
7. Le quantità in carico non superano mai la quantità totale dell'oggetto.
8. Nessuna notifica per riga; al più una notifica per assegnatario, se richiesta.
9. Il riepilogo dell'impatto mostra l'effetto su conti e oggetti prima della conferma.
10. Movimenti e assegnazioni importati conservano il job di origine.
11. Un errore in qualunque sezione annulla tutto il commit e avvia la compensazione delle identità.
12. Le prestazioni restano entro gli obiettivi della specifica di base.
13. Una seconda importazione dello stesso file, saldi iniziali compresi, supera la validazione e non crea righe nuove.

## Adozione e compatibilità

- La migrazione aggiunge colonne con valori predefiniti e non modifica i dati esistenti.
- Le nuove sezioni compaiono solo con le funzionalità richieste e con `ONBOARDING_IMPORT`.
- I workbook preparati prima restano validi.
- Cambia la ripetizione dei saldi iniziali: un saldo uguale a quello già registrato, che oggi blocca la validazione con `OPENING_BALANCE_NOT_ALLOWED`, viene saltato.
- Il ricalcolo delle aperture dopo i saldi iniziali cambia un comportamento esistente: un'importazione futura di saldi iniziali in un anno con esercizi successivi creerà le aperture che oggi mancano. Le importazioni già applicate non vengono corrette automaticamente: un ricalcolo manuale dalla scheda Esercizi le allinea.
- Rollback: la versione precedente ignora le nuove colonne. I job con le nuove sezioni non ancora applicati vanno annullati prima del rollback.

## Piano di sviluppo

Lo sviluppo procede in sei fasi, ciascuna su un ramo verificato e unibile da solo. Le nuove sezioni compaiono appena `OnboardingSection` le contiene. Per questo restano fuori da `OnboardingImportService.availableSections()` e dal template finché la fase 5 non è chiusa: le fasi intermedie non cambiano la procedura guidata.

La specifica è approvata e non ha requisiti aperti: lo sviluppo può partire dalla fase 1.

| Fase | Contenuto | Moduli | Dipende da | Dimensione |
| ---: | --- | --- | --- | --- |
| 1 | Ricalcolo delle aperture condiviso | BE | — | media |
| 2 | Modello dati, sezioni e template | BE, FE | — | piccola |
| 3 | Movimenti e trasferimenti: validazione e commit | BE | 1, 2 | alta |
| 4 | Assegnazioni: validazione e commit | BE | 2, 3 | media |
| 5 | Anteprima dell'impatto e procedura guidata | BE, FE | 3, 4 | media |
| 6 | Provenienza nelle pagine e chiusura | BE, FE, documentazione | 5 | piccola |

Le fasi 3 e 4 sono indipendenti nel contenuto, ma modificano gli stessi servizi (`OnboardingValidationService`, `OnboardingDomainApplicationService`): vanno in sequenza. La fase 1 si unisce subito, perché corregge un comportamento esistente.

### Fase 1: ricalcolo delle aperture condiviso

- `recalculateFollowingYears`, `recalculateOpening`, `balance` ed `ensureYear` escono da `FinanceService` e passano in un componente di `service/finance`. `NoticesAspect` non intercetta quel componente, quindi il ricalcolo non genera notifiche di riporto. `FinanceService` lo usa senza cambiare comportamento.
- `balance` oggi legge tutti i movimenti dell'anno per ogni conto e filtra in memoria. Il componente somma per conto in SQL.
- L'applicazione dei saldi iniziali usa `ensureYear` invece della propria copia e, dopo i saldi, ricalcola le aperture dal primo anno toccato.
- Correzione del difetto esistente sul saldo iniziale indicato con il riferimento del conto (vedi i punti di attenzione).
- Un saldo iniziale uguale a quello già registrato viene saltato invece di bloccare la validazione, come stabilisce la sezione [Riferimenti e ripetizione](#riferimenti-e-ripetizione). Il controllo usa lo stesso conto che risolve il commit, per nome o per riferimento.
- Test:
  - `FinanceServiceTest` invariato;
  - nuovo test del componente;
  - IT con un saldo iniziale importato in un anno che ha esercizi successivi;
  - IT con una seconda importazione dello stesso file di saldi iniziali, che salta le righe uguali.

### Fase 2: modello dati, sezioni e template

- Migrazione tenant con le colonne di provenienza, `import_key` e `notify_assignees`; enum dell'origine delle assegnazioni e motivo `IMPORTED` in `InventoryRevisionReason`.
- `OnboardingSection` riceve `ASSIGNMENTS`, `MOVEMENTS` e `TRANSFERS` con le loro colonne. Le sezioni sono salvate come stringhe, quindi l'ordine dell'enum non tocca i dati esistenti.
- Gli switch esaustivi di `OnboardingValidationService` (`validateRequired`, `key`, `keyColumn`) e di `OnboardingTemplateService` (`example`, `addValidations`) ricevono i nuovi casi, ancora senza regole di dominio.
- Foglio `Istruzioni` con le nuove regole.
- Frontend: tipo `OnboardingSection` in `onboarding.module.ts`, etichette delle sezioni e dei codici in `onboarding.component.ts`.
- Test: `OnboardingTemplateServiceTest` per fogli, esempi e convalide.

### Fase 3: movimenti e trasferimenti

- Chiavi di ripetizione: UUID di versione 5 con uno spazio dei nomi fisso per sezione. Java offre solo la versione 3 (`UUID.nameUUIDFromBytes`), quindi serve un piccolo metodo con SHA-1. Gli spazi dei nomi sono costanti che non cambiano più.
- Validazione con un numero fisso di query:
  - chiavi esistenti, eliminate comprese, lette a blocchi;
  - conti, categorie e saldi iniziali letti una volta.
- Regole e codici della sezione [Movimenti](#movimenti) e della sezione [Trasferimenti](#trasferimenti), ripetute nel preflight.
- Commit: passi 8, 9 e 10 del [commit applicativo](#commit-applicativo).
  - Le gambe dei trasferimenti seguono `FinanceService.createTransfer`.
  - `riconciliato = SI` registra autore e istante dell'applicazione.
  - Inserimenti a blocchi.
  - Ricalcolo con il componente della fase 1.
- I codici dei problemi diventano costanti condivise da validazione, rapporto e test.
- Test:
  - `OnboardingValidationServiceTest` e `OnboardingDomainApplicationServiceTest`;
  - in `OnboardingImportIT`, saldi uguali a quelli dei movimenti inseriti con `FinanceService`, seconda importazione senza doppioni, conflitto nato dopo la validazione e misura con 5.000 movimenti su tre esercizi.

### Fase 4: assegnazioni

- Validazione:
  - oggetto e utente, con l'e-mail normalizzata;
  - quantità sommate su più righe e su quelle già in carico;
  - gli avvisi `USER_INACTIVE`, `ITEM_UNSAFE_ISSUE`, `ASSIGNMENT_EXPIRED` e `ASSIGNMENT_NOT_IN_LOAN_SHEET`.
- Commit al passo 4. Gli oggetti si bloccano in ordine di identificativo, per non andare in stallo con le assegnazioni manuali: serve una variante a insiemi di `InventoryItemRepository.findForUpdate`. Le quantità si ricontrollano dopo il blocco.
- `assigned_at` viene dalla data di consegna nel fuso del tenant (`TenantTimeZoneService`).
- La revisione 1 `IMPORTED`, senza decisione, si salva con `saveAll`. L'aspetto delle notifiche intercetta solo `save`.
- Fase D: una notifica per assegnatario con la chiave `onboarding:{jobId}:ASSIGNMENTS_REVIEW:{userId}`, solo con `notifyAssignees`.
- Test:
  - unitari sulle regole;
  - IT senza notifiche per riga e con una notifica per assegnatario solo se richiesta;
  - IT con le prese visione in attesa contate dalla dashboard esistente.

### Fase 5: anteprima dell'impatto e procedura guidata

- `GET /api/onboarding/imports/{id}/impact`, calcolato dallo staging e dai dati correnti con letture aggregate, con `Cache-Control: no-store`.
- `apply` accetta `notifyAssignees`; il CSV si scarica anche per le nuove sezioni.
- Frontend:
  - le nuove sezioni nel passo **Prepara**;
  - il riepilogo dell'impatto nel passo **Controlla**;
  - l'opzione sugli assegnatari nel passo **Conferma**;
  - i conteggi nel comando **Avvia importazione**.
- Le nuove sezioni entrano in `availableSections()`.
- Test: `onboarding.component.spec.ts`, `onboarding.service.spec.ts` e IT dell'impatto senza scritture.

### Fase 6: provenienza nelle pagine e chiusura

- Filtro per job di origine nell'elenco dei movimenti e filtro per provenienza nella vista amministrativa dell'inventario. L'assegnazione mostra «Importata il gg/mm/aaaa». L'esito dell'importazione collega le due pagine già filtrate.
- Voci `ONB-017` e successive nel [runbook dei test](runbook-test.md) per il collaudo manuale.
- Aggiornamento della [specifica di base](tenant-onboarding-import-spec.md#evoluzioni-successive-compatibili). La [esportazione dei dati del tenant](tenant-data-export-spec.md) potrà produrre le nuove sezioni.
- Catalogo: stato `implemented`, prove e soglie di copertura aggiornate.
- Verifiche: `./mvnw verify -Dtaurus.test.requireDocker=true`, `npm run test:coverage`, `npm run build` e i validatori del catalogo.

### Punti di attenzione

- **Difetto esistente sul saldo iniziale.** La validazione cerca il conto del saldo iniziale solo per nome. Se la riga usa il `riferimento` di un conto del file che riutilizza un conto esistente con movimenti, la validazione passa. Il commit poi fallisce e avvia la compensazione delle identità. Il risultato viene dalla lettura del codice e va confermato con un test nella fase 1.
- **Prestazioni del ricalcolo.** Senza la somma in SQL della fase 1, cinque anni di storico su più conti rallentano anche la gestione economica, che usa lo stesso calcolo.
- **Notifiche delle revisioni.** `InventoryAssignmentRevisionRepository.save` notifica sempre l'assegnatario. Il commit deve usare solo `saveAll`, e un test lo verifica: un `save` aggiunto in seguito invierebbe una notifica per ogni assegnazione importata.

## Decisioni rinviate

- Annullamento di un'importazione applicata tramite `import_job_id`, con le regole di eliminazione dei movimenti e di cancellazione delle assegnazioni.
- Assegnazioni storiche già riconsegnate.
- Collegamento dei movimenti agli eventi, quando gli eventi saranno importabili.
- Collegamento delle assegnazioni importate al foglio di affidamento già emesso, come variazione proposta all'amministratore.

## Requisiti aperti

Nessuno: le decisioni sono raccolte nella sezione [Decisioni](#decisioni).
