# Esportazione dei dati del tenant

Produce, su richiesta di un amministratore, una copia dei dati del tenant nello stesso formato del workbook di [Onboarding guidato e importazione iniziale del tenant](tenant-onboarding-import-spec.md). Il file si può rileggere con l'importazione in un'altra installazione o in un altro ambiente, oppure conservare come copia leggibile.

## Stato del documento

ID catalogo: `tenant-data-export`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

Taurus sa leggere un workbook versionato con sei sezioni: strumenti, utenti, inventario, categorie, conti e saldi iniziali. Non sa produrne uno dai dati correnti.

Un'associazione che cambia installazione, o che vuole provare una configurazione in un ambiente di prova, deve quindi ricopiare le anagrafiche a mano. Le esportazioni esistenti (rendiconti economici, fogli di affidamento, etichette) servono ad altro e non si possono reimportare.

Nel codice attuale:

- ogni esportazione è sincrona e costruita in memoria. `FinanceReportService` non ha limiti di dimensione né paginazione;
- non esiste un job generico «genera, poi scarica entro una scadenza». I modelli più vicini sono il job dell'importazione (`OnboardingWorker`, asincrono dopo il commit, ripresa con `FOR UPDATE SKIP LOCKED`) e l'incisione delle partiture (file in `media_asset`, pulizia dopo 7 giorni);
- non c'è una tabella di audit generica. I download sensibili lasciano righe dedicate (`inventory_loan_sheet_export`), log o notifiche, e le notifiche si cancellano dopo 365 giorni;
- `OnboardingReportService.safe` neutralizza le formule soltanto nel rapporto dell'importazione;
- l'importazione rifiuta le celle con formula (`<f>`), ignora il foglio `Istruzioni` e segnala come avviso i fogli sconosciuti (`SHEET_UNKNOWN`).

## Obiettivo

1. Generare un workbook che l'importazione accetta senza modifiche su un tenant vuoto con le stesse funzionalità.
2. Generarlo in modo asincrono, senza bloccare richieste HTTP né caricare in memoria più di una sezione per volta.
3. Rendere evidente e tracciato che il file contiene dati personali: chi lo ha generato, chi lo ha scaricato, quando scade.
4. Seguire le sezioni dell'importazione: quando l'[importazione di movimenti e assegnazioni](tenant-onboarding-movements-assignments-spec.md) sarà disponibile, l'esportazione produrrà anche quelle sezioni.

## Fuori scope

- Backup del database o ripristino di un tenant: l'esportazione non sostituisce i backup dell'installazione.
- Sezioni che l'importazione non sa rileggere: eventi, catalogo musicale, file, preparazione, presenze, notifiche, fogli di affidamento, firme.
- Formato CSV, motivato in [Decisioni](#decisioni).
- Esportazione pseudonimizzata per ambienti di prova.
- Esportazione dei dati di un singolo socio (diritto di accesso e portabilità): la gestisce l'amministratore con gli strumenti esistenti, come indica l'informativa privacy.
- Esportazioni pianificate o automatiche.

## Decisioni

| Aspetto | Decisione |
| --- | --- |
| Chi esporta | Super Admin e Admin del tenant attivo, come l'importazione; il Direttivo no, perché la [specifica del ruolo](board-role-spec.md) lascia all'amministratore configurazione e strumenti tecnici |
| Funzionalità | Nessun flag nuovo; un'opzione d'installazione `application.tenant-export.enabled`, attiva per impostazione predefinita |
| Sezioni | Le sezioni dell'importazione disponibili per le funzionalità attive del tenant; i dati di una funzionalità disattivata non si esportano |
| Formato | Solo XLSX con template `1`, lo stesso dell'importazione |
| Esecuzione | Job asincrono nel tenant, con ripresa dopo un riavvio |
| Conservazione del file | 7 giorni, poi cancellazione del file; il job resta come traccia per 365 giorni |
| Download | Solo l'autore della richiesta, quante volte vuole entro la scadenza; ogni download è registrato |
| Avvisi | Notifica di file pronto all'autore; notifica a tutti gli amministratori al primo download |
| Accesso | Voce **Esportazione dati** nel menu di amministrazione, per Super Admin e Admin, anche senza la funzionalità `ONBOARDING_IMPORT` |
| Oltre i limiti dell'importazione | Archivio ZIP di workbook numerati; se il primo workbook supera i limiti, l'inventario passa nei workbook successivi |

Sono confermati l'esclusione del Direttivo, la conservazione del file per 7 giorni e il download senza limite di numero entro la scadenza. Citare l'esportazione nell'informativa resta una scelta del tenant, titolare del trattamento, come indica la sezione [Sicurezza e privacy](#sicurezza-e-privacy).

Il CSV è escluso perché i valori che iniziano con `=`, `+`, `-` o `@` andrebbero neutralizzati con un apice. Il dato reimportato cambierebbe, perché l'importazione non toglie l'apice. Nell'XLSX gli stessi valori sono celle di testo, che il foglio di calcolo non esegue, e tornano identici all'importazione.

## Contenuto

### Regole comuni

- Ogni riga esportata deve superare la validazione dell'importazione su un tenant vuoto con le stesse funzionalità. Un test lo verifica per ogni sezione.
- Si esportano i record non eliminati logicamente, in ordine stabile.
- Le colonne `riferimento` sono derivate dall'identificativo interno, con prefisso per sezione: `STR-12`, `UTENTE-40`, `CONTO-3`. Due esportazioni dello stesso tenant producono gli stessi riferimenti.
- Date in ISO `YYYY-MM-DD`, importi con punto decimale e al più quattro decimali, valori enumerati con i codici del template.
- I campi che il template non prevede non si esportano. Il foglio `Istruzioni` li elenca sezione per sezione.

### Sezioni

| Sezione | Cosa si esporta | Cosa resta fuori |
| --- | --- | --- |
| `Strumenti` | tutti gli strumenti, con suono e trasposizione | organico e strumenti derivati dell'[editor di scrittura musicale](music-writing-editor-spec.md) |
| `Utenti` | utenti con e-mail, attivi e non attivi (`attivo = NO`); ruoli senza prefisso `ROLE_`; strumenti con i riferimenti del foglio `Strumenti` | utenti senza e-mail, compresi quelli anonimizzati da una cancellazione GDPR; il ruolo Super Admin, che l'importazione non ammette |
| `Inventario` | oggetti con numero, nome, descrizione, quantità totale, valore, condizione | regime del comodato, marca e modello, numero di serie, foto, guasti |
| `Categorie` | categorie attive | categorie archiviate |
| `Conti` | conti attivi | conti archiviati, con il loro saldo |
| `Saldi iniziali` | vedi sotto | — |

Le categorie e i conti archiviati restano fuori perché l'importazione li creerebbe attivi.

### Saldi iniziali e storico economico

Senza le sezioni dei movimenti, il saldo iniziale di ogni conto attivo è il saldo alla data dell'esportazione, con quella data. Nel tenant di destinazione i conti ripartono dal saldo reale, senza storico.

Con le sezioni `Movimenti` e `Trasferimenti` disponibili, il dialogo chiede da quale esercizio esportare lo storico:

- il saldo iniziale di ogni conto è quello al 1 gennaio dell'esercizio scelto. Per un conto aperto dopo quella data è il suo saldo iniziale (`initial_balance = true`), con la sua data;
- seguono i movimenti ordinari e i trasferimenti non eliminati da quella data, con riferimenti `MOV-{id}` e `TRF-{transfer_group}`;
- le aperture generate dal riporto annuale non si esportano: l'importazione le ricalcola;
- il collegamento agli eventi, gli allegati e le liquidazioni dei compensi non si esportano. La controparte e la descrizione restano.

Un conto archiviato con movimenti nel periodo blocca la scelta di quell'esercizio. Il dialogo lo indica e propone un esercizio successivo all'ultimo movimento del conto, oppure la sua riattivazione.

### Assegnazioni

Con la sezione `Assegnazioni` disponibile, si esportano le assegnazioni `ACTIVE` e `PARTIALLY_RETURNED`. La quantità è quella ancora in carico; la data di consegna e la scadenza sono quelle correnti. Revisioni, prese visione e fogli di affidamento non si esportano: nel tenant di destinazione il socio conferma di nuovo l'assegnazione.

### Limiti dell'importazione

Il file deve rispettare i limiti dell'importazione: 5.000 righe, 2.000 utenti, 400.000 celle, 10 MB.

Se i dati li superano, l'esportazione produce un archivio ZIP di workbook numerati da importare in ordine:

1. `01-anagrafiche.xlsx`: strumenti, utenti, inventario, categorie, conti, saldi iniziali;
2. `02-inventario.xlsx` e seguenti, solo se il primo workbook supera i limiti: l'inventario, a blocchi entro i limiti, che in quel caso non compare nel primo workbook;
3. i workbook seguenti: movimenti, trasferimenti e assegnazioni, divisi per esercizio e poi per blocchi entro i limiti.

L'inventario si può separare perché le sue righe non hanno riferimenti ad altre sezioni, e le assegnazioni indicano l'oggetto con il numero d'inventario.

Nei workbook successivi al primo, i conti si indicano col nome e gli utenti con l'e-mail, perché l'importazione risolve i riferimenti solo dentro lo stesso file. I nomi dei conti attivi sono univoci, quindi il riferimento resta esatto.

Se strumenti, utenti, categorie, conti e saldi iniziali superano da soli i limiti (per esempio più di 2.000 utenti), il job termina con `EXPORT_LIMIT_EXCEEDED` e il dialogo indica la sezione.

### Foglio `Istruzioni`

L'importazione ignora il foglio `Istruzioni`, che l'esportazione usa per:

- tenant, data e ora di generazione, autore della richiesta, versione di Taurus;
- sezioni incluse, conteggi per sezione, esercizio iniziale dello storico;
- campi e record non esportati, sezione per sezione;
- ordine di importazione dei workbook, se sono più di uno;
- l'avviso sui dati personali.

Il foglio nascosto `_taurus` contiene la versione del template, come nel modello scaricabile.

## Flusso

1. L'amministratore apre **Esportazione dati** dal menu di amministrazione e sceglie **Esporta dati**.
2. Il dialogo mostra le sezioni disponibili con il numero di righe, l'esercizio iniziale dello storico se disponibile e l'opzione **Escludi le date di nascita**.
3. Una casella obbligatoria conferma la presa d'atto: «Il file conterrà dati personali dei soci. Conservalo in un luogo protetto e cancellalo quando non serve più.»
4. Il comando crea il job e risponde `202`. La pagina mostra lo stato aggiornato con lettura condizionale, come l'importazione.
5. Quando il file è pronto, l'autore riceve una notifica e trova il comando **Scarica** con la data di scadenza.
6. Dopo 7 giorni il file viene cancellato e il job mostra «Scaduto».

Al più un job in coda o in esecuzione per tenant: una seconda richiesta risponde `409 tenantExport.job.running`. Un job pronto non impedisce una nuova richiesta.

## Modello dati

Migrazione tenant `yyyyMMddHHmmss_tenant_data_export.xml`, inclusa in `tenant-master.xml`.

### `tenant_export_job`

| Campo | Regola |
| --- | --- |
| `id`, campi di audit, `entity_version` | come `TenantAuditedEntity` |
| `status` | `QUEUED`, `RUNNING`, `READY`, `FAILED`, `EXPIRED` |
| `requested_by` | subject dell'autore |
| `idempotency_key` | UUID dell'header `Idempotency-Key`; univoco con `requested_by` |
| `sections` | JSONB, sezioni incluse |
| `history_from_year` | facoltativo |
| `exclude_birth_dates` | booleano |
| `template_version` | intero, oggi `1` |
| `started_at`, `completed_at`, `expires_at` | istanti |
| `resume_claimed_at` | per la ripresa dopo un riavvio |
| `media_asset_id` | file generato, categoria `tenant-exports`; `RESTRICT` finché valorizzato |
| `file_name`, `file_size`, `file_sha256`, `part_count` | metadati del file |
| `counts` | JSONB, righe per sezione |
| `last_error_code` | codice tecnico, senza dati personali |
| `personal_data_acknowledged_at` | istante della presa d'atto |

Vincoli: check sugli stati e indice unico parziale `uq_tenant_export_running` sulle righe `QUEUED` o `RUNNING` non eliminate.

### `tenant_export_download`

| Campo | Regola |
| --- | --- |
| `id` | identificativo |
| `job_id` | FK in cascata verso il job |
| `downloaded_by` | subject |
| `downloaded_at` | istante |
| `file_sha256` | impronta del file consegnato |

La tabella non conserva indirizzi IP né user agent.

## Generazione

`TenantExportWorker` parte dopo il commit della richiesta, come `OnboardingWorker`:

1. prende il job con `FOR UPDATE SKIP LOCKED` e lo porta a `RUNNING`;
2. legge i dati in una transazione di sola lettura `REPEATABLE READ`, così tutte le sezioni fotografano lo stesso istante;
3. scrive con `SXSSFWorkbook` in streaming su un file temporaneo, una sezione per volta, leggendo a pagine;
4. calcola SHA-256 e dimensione, salva il file in `media_asset` e porta il job a `READY` con `expires_at`;
5. accoda la notifica all'autore.

Un errore porta il job a `FAILED` con un codice (`EXPORT_TECHNICAL_FAILURE`, `EXPORT_LIMIT_EXCEEDED`) e cancella il file temporaneo. Un job rimasto `RUNNING` dopo un riavvio viene ripreso da `TenantExportRecoveryScheduler`, che riparte da capo.

I nomi delle sezioni, le intestazioni e il foglio `_taurus` vengono da `OnboardingSection` e `OnboardingTemplateService`, senza copie. Un test genera un'esportazione e la importa su un tenant vuoto, confrontando i record risultanti con quelli d'origine.

## API

Tutte sotto `/api/tenant-export`, con `Cache-Control: no-store`, per Super Admin e Admin del tenant attivo.

| Metodo | Percorso | Risposta |
| --- | --- | --- |
| `GET` | `/context` | sezioni disponibili con conteggi, esercizi dello storico, limiti, conti archiviati che bloccano un esercizio |
| `POST` | `/jobs` | `202` con `Location`; header `Idempotency-Key` obbligatorio |
| `GET` | `/jobs` | ultimi job del tenant, senza file |
| `GET` | `/jobs/{id}` | stato con `ETag` e `304` |
| `GET` | `/jobs/{id}/file` | il file, solo per l'autore e solo in `READY` |
| `DELETE` | `/jobs/{id}` | cancella subito il file; il job passa a `EXPIRED` |

Corpo di `POST /jobs`:

```json
{
  "sections": ["INSTRUMENTS", "USERS", "INVENTORY", "CATEGORIES", "ACCOUNTS", "OPENING_BALANCES"],
  "historyFromYear": null,
  "excludeBirthDates": false,
  "personalDataAcknowledged": true
}
```

Il download risponde con `Content-Disposition: attachment`, `X-Content-Type-Options: nosniff` e `Cache-Control: no-store`. Il nome del file è `taurus-export-{tenant}-{yyyyMMdd-HHmm}.xlsx` oppure `.zip`.

### Errori

| Stato | Chiave | Caso |
| --- | --- | --- |
| `400` | `tenantExport.sections.required` | nessuna sezione |
| `400` | `tenantExport.sections.invalid` | sezione sconosciuta o non disponibile |
| `400` | `tenantExport.acknowledgment.required` | presa d'atto mancante |
| `400` | `tenantExport.idempotency.required` | header mancante o non valido |
| `403` | `tenantExport.disabled` | opzione d'installazione spenta |
| `403` | `tenantExport.file.forbidden` | download di un altro utente |
| `404` | `tenantExport.job.notFound` | job di un altro tenant o inesistente |
| `409` | `tenantExport.job.running` | job già in coda o in esecuzione |
| `409` | `tenantExport.idempotency.conflict` | stessa chiave con un corpo diverso |
| `409` | `tenantExport.file.expired` | file scaduto o cancellato |
| `422` | `tenantExport.history.blocked` | esercizio bloccato da un conto archiviato |

L'area `tenantExport` è nuova: va aggiunta all'elenco delle aree dello [standard degli errori](application-errors-standard.md).

## Notifiche

Seguono lo [stile editoriale delle notifiche](notification-editorial-style.md), con sorgente `TENANT`:

| Evento | Destinatari | Titolo | Descrizione |
| --- | --- | --- | --- |
| file pronto | autore | `Tenant: esportazione dei dati pronta` | «Il file resta disponibile fino al gg/mm/aaaa.» |
| esportazione non riuscita | autore | `Tenant: esportazione dei dati non riuscita` | «Riprova più tardi. Se il problema continua, contatta l'assistenza.» |
| primo download | Admin e Super Admin attivi | `Tenant: dati esportati` | «“Nome Cognome” ha scaricato l'esportazione dei dati del tenant.» |

La notifica del download non è esclusa per l'autore, come le notifiche economiche. I download successivi al primo sono registrati ma non notificati.

## Sicurezza e privacy

- Il file contiene nomi, e-mail e, salvo esclusione, date di nascita. Gli importi e le controparti dei movimenti possono contenere nomi di soci.
- Il file è conservato nello storage del tenant come gli altri `media_asset` e cancellato alla scadenza da `TenantExportCleanupScheduler`. Lo stesso scheduler rimuove i job oltre i 365 giorni.
- Log e metriche contengono identificativo del job, stato, conteggi e durata, mai valori esportati.
- Il download verifica tenant, ruolo, autore e stato a ogni richiesta.
- Le celle sono scritte come testo o numero, mai come formula.
- Base giuridica, informativa e destinatari del file restano responsabilità del tenant, titolare del trattamento: è il tenant a decidere se citare l'esportazione nella propria informativa.

## Configurazione

```yaml
application:
  tenant-export:
    enabled: true
    file-retention-days: 7
    job-retention-days: 365
    cleanup-cron: "0 45 4 * * *"
    page-size: 500
```

## Osservabilità

- `taurus.tenant_export.jobs` per esito;
- `taurus.tenant_export.duration` e `taurus.tenant_export.rows` per sezione;
- `taurus.tenant_export.downloads`.

## Interfaccia

- Pagina **Esportazione dati** (`/admin/tenant-export`) nel menu di amministrazione, per Super Admin e Admin, visibile anche senza la funzionalità `ONBOARDING_IMPORT`. Con l'opzione d'installazione spenta la pagina mostra il messaggio di `tenantExport.disabled`.
- Comando **Esporta dati** nella pagina.
- Dialogo con sezioni, conteggi, esercizio iniziale dello storico, esclusione delle date di nascita, presa d'atto.
- Elenco degli ultimi job con stato in italiano («In coda», «In preparazione», «Pronto», «Non riuscito», «Scaduto»), dimensione, scadenza, comando **Scarica** per l'autore e **Elimina file**.
- Le etichette non mostrano stati tecnici né codici di errore.
- Utilizzabile da tastiera e su schermi stretti.

## Strategia di test

### Backend

- `TenantExportServiceTest`:
  - sezioni secondo le funzionalità;
  - riferimenti stabili;
  - utenti senza e-mail e ruolo Super Admin esclusi;
  - saldi alla data e saldi all'inizio dell'esercizio;
  - divisione in più workbook, con l'inventario nei workbook successivi quando il primo supera i limiti.
- `TenantExportRoundTripIT`: esportazione e importazione su un tenant vuoto, con confronto record per record; con più workbook, importazione di ciascuno nell'ordine indicato; con le sezioni dei movimenti, saldi uguali alla data di esportazione.
- `TenantExportIT`:
  - autorizzazioni per ruolo;
  - isolamento tra tenant;
  - un solo job attivo;
  - idempotenza;
  - download solo all'autore;
  - registro dei download;
  - `409` dopo la scadenza;
  - ripresa dopo riavvio;
  - assenza di dati personali nei log.
- Prestazioni: un tenant con 2.000 utenti e 5.000 oggetti si esporta in due workbook entro 60 secondi in staging, con memoria del worker sotto i 128 MB.

### Frontend

Spec del dialogo, del servizio e dell'elenco: presa d'atto obbligatoria, chiave di idempotenza conservata tra i tentativi, lettura condizionale, etichette italiane.

## Criteri di accettazione

1. Solo Super Admin e Admin del tenant attivo esportano.
2. Il workbook prodotto supera la validazione dell'importazione su un tenant vuoto con le stesse funzionalità.
3. Due esportazioni degli stessi dati producono gli stessi riferimenti.
4. I dati che il template non prevede sono elencati nel foglio `Istruzioni`.
5. La generazione è asincrona, riprende dopo un riavvio e non legge più di una pagina per volta.
6. Il file scade dopo 7 giorni e viene cancellato dallo storage.
7. Solo l'autore scarica il file; ogni download è registrato.
8. Gli amministratori ricevono una notifica al primo download.
9. Nessun valore esportato compare in log, metriche o notifiche.
10. Con dati oltre i limiti dell'importazione, l'esportazione produce workbook numerati, ciascuno importabile così com'è.

## Adozione

- La migrazione crea due tabelle nuove e non tocca i dati esistenti.
- Le sezioni dei movimenti e delle assegnazioni si aggiungono quando l'importazione le supporta, senza cambiare la versione del template.
- Rollback: la versione precedente ignora le tabelle. I file in `tenant-exports` vanno cancellati prima, oppure lasciati alla pulizia dei file orfani.

## Piano di sviluppo

Lo sviluppo procede in sei fasi, ciascuna su un ramo verificato e unibile da solo. Durante lo sviluppo `application.tenant-export.enabled` vale `false` e le API rispondono `403 tenantExport.disabled`. L'interfaccia arriva con la fase 5, che porta l'opzione al valore `true` previsto dalle [decisioni](#decisioni).

La specifica è approvata e non ha requisiti aperti: lo sviluppo può partire dalla fase 1.

| Fase | Contenuto | Moduli | Dipende da | Dimensione |
| ---: | --- | --- | --- | --- |
| 1 | Basi condivise con l'importazione e lo storage | BE | — | piccola |
| 2 | Modello dati, job e API | BE | 1 | media |
| 3 | Generazione delle sei sezioni e più workbook | BE | 2 | media |
| 4 | Download, registro e notifiche | BE | 3 | piccola |
| 5 | Interfaccia e attivazione | FE, BE, documentazione | 4 | media |
| 6 | Storico economico e assegnazioni | BE, FE | 5 e la [voce 12](tenant-onboarding-movements-assignments-spec.md) | media |

Le fasi da 1 a 5 non dipendono dalla voce 12: producono l'esportazione delle sei sezioni attuali. La fase 6 parte quando l'importazione di movimenti e assegnazioni rende disponibili le nuove sezioni.

### Fase 1: basi condivise con l'importazione e lo storage

- `OnboardingTemplateService.xlsx` scrive intestazioni, foglio `_taurus` e convalide dentro un solo metodo, su `XSSFWorkbook`. Queste parti passano in un componente che lavora anche su `SXSSFWorkbook`. Il modello scaricabile resta identico, e un test lo verifica. Apache POI 6 è già una dipendenza (`poi-ooxml`).
- `TenantStorageService.writeAtomically` e `MediaService.store` accettano solo `byte[]`. Una variante riceve un file temporaneo, calcola SHA-256 durante la copia e lo sposta nello storage del tenant senza caricarlo in memoria. Lo stesso vale per la lettura del download.
- `TenantTransactionExecutor` ha un solo modello di transazione (`REQUIRES_NEW`, isolamento predefinito). Una variante di sola lettura con `REPEATABLE READ` serve alla generazione: oggi nel codice non c'è nessuna transazione di quel tipo.
- Test: componente del workbook su entrambe le implementazioni, salvataggio da file con impronta e dimensione corrette.

### Fase 2: modello dati, job e API

- Migrazione tenant con `tenant_export_job` e `tenant_export_download`. `MediaRepository.isUnreferenced` riceve la nuova tabella, accanto a `onboarding_import_job`, così un file di un job `READY` non risulta mai senza riferimenti.
- `TenantExportProperties` in `ApplicationProperties` e blocco `application.tenant-export` in `application.yml`.
- `TenantExportService` e `TenantExportResource` sotto `/api/tenant-export`, con un matcher per Super Admin e Admin in `SecurityConfiguration`:
  - `GET /context`: le sezioni vengono da `OnboardingImportService.availableSections()`, quindi seguono le funzionalità del tenant e le future sezioni della voce 12;
  - `POST /jobs`: un secondo job attivo si ferma sull'indice unico parziale e risponde `409 tenantExport.job.running`;
  - `GET /jobs` e `GET /jobs/{id}`: lo stato usa `ETag` e `304` come `OnboardingResource`;
  - `DELETE /jobs/{id}`.
- `TenantExportWorker` parte dopo il commit (`@Async`, `@TransactionalEventListener`), come `OnboardingWorker`. In questa fase produce un workbook vuoto con il solo foglio `Istruzioni`.
- `TenantExportRecoveryScheduler` scandisce i tenant attivi come `OnboardingRecoveryScheduler`, con `for update skip locked` e `resume_claimed_at`. Riprende i job `RUNNING` e anche quelli `QUEUED` fermi, per esempio se l'evento dopo il commit si è perso.
- `TenantExportCleanupScheduler` cancella i file scaduti e i job oltre la conservazione.
- Area `tenantExport` nello [standard degli errori](application-errors-standard.md), con i messaggi del frontend nello stesso commit: `check-error-catalog.mjs` rifiuta un codice del backend senza messaggio.
- Test: in `TenantExportIT` autorizzazioni, isolamento tra tenant, un solo job attivo, idempotenza e ripresa dopo un riavvio.

### Fase 3: generazione delle sei sezioni e più workbook

- Un generatore per sezione legge a pagine di `page-size` righe nella transazione `REPEATABLE READ` e scrive su `SXSSFWorkbook` in un file temporaneo. I file temporanei del tenant sono già ripuliti dopo 24 ore se un errore li lascia indietro.
- Regole della sezione [Contenuto](#contenuto):
  - riferimenti `STR-{id}`, `UTENTE-{id}` e `CONTO-{id}`;
  - utenti senza e-mail e ruolo Super Admin esclusi;
  - opzione **Escludi le date di nascita**;
  - categorie e conti archiviati esclusi;
  - saldo di ogni conto attivo alla data dell'esportazione.
- Il saldo per conto si legge con una somma in SQL. La fase 1 della voce 12 prevede lo stesso calcolo per i riporti: se è già disponibile, si riusa.
- Foglio `Istruzioni` con autore, conteggi, campi e record non esportati, avviso sui dati personali.
- Se il primo workbook supera i limiti dell'importazione, l'inventario passa in `02-inventario.xlsx` e seguenti e il file diventa un archivio ZIP, con `part_count` e l'ordine di importazione nel foglio `Istruzioni`. Se strumenti, utenti, categorie, conti e saldi iniziali superano da soli i limiti, il job termina con `EXPORT_LIMIT_EXCEEDED`. I limiti si leggono da `application.onboarding`, senza copiarne i valori.
- Il file passa in `media_asset` con categoria `tenant-exports`; il job diventa `READY` con `expires_at`.
- Notifiche «pronta» e «non riuscita» all'autore, con sorgente `TENANT`. Metriche `taurus.tenant_export.jobs`, `duration` e `rows`.
- Test:
  - `TenantExportServiceTest` per ogni regola;
  - `TenantExportRoundTripIT`, che importa il file su un tenant vuoto con Keycloak simulato come `OnboardingImportIT` e confronta i record; con più workbook li importa nell'ordine indicato;
  - la misura di tempo e memoria, con 2.000 utenti e 5.000 oggetti in due workbook.

### Fase 4: download, registro e notifiche

- `GET /jobs/{id}/file` controlla a ogni richiesta tenant, ruolo, autore e stato, e restituisce il file dallo storage con le intestazioni della sezione [API](#api). Non passa da `MediaService.streamFile`, che applica le regole di accesso degli spartiti.
- Ogni download scrive una riga in `tenant_export_download`. Il primo avvisa gli Admin e i Super Admin attivi; quelli successivi sono solo registrati.
- Metrica `taurus.tenant_export.downloads`.
- Test: in `TenantExportIT` download solo all'autore, registro dei download, `409` dopo la scadenza e assenza dei valori esportati nei log.

### Fase 5: interfaccia e attivazione

- Pagina **Esportazione dati** (`/admin/tenant-export`) nel menu di amministrazione, per Super Admin e Admin, con `canActivateAuthRole` e senza `tenantFeatureGuard`: l'esportazione non ha un flag del tenant e non dipende da `ONBOARDING_IMPORT`. Con l'opzione d'installazione spenta mostra il messaggio di `tenantExport.disabled`.
- Nella pagina il comando **Esporta dati**, il dialogo e l'elenco degli ultimi job:
  - stati in italiano;
  - presa d'atto obbligatoria;
  - chiave di idempotenza conservata tra i tentativi;
  - lettura condizionale dello stato.
- Per i componenti PrimeNG si consulta `docs/llms-full.md`. Passo della guida per la nuova pagina e nuova revisione del catalogo della guida.
- `application.tenant-export.enabled` torna `true`.
- Voci nel [runbook dei test](runbook-test.md) per il collaudo manuale: generazione, download, scadenza e importazione del file in un altro ambiente.
- Catalogo: stato `implemented` per le sei sezioni, prove e soglie di copertura aggiornate.
- Verifiche: `./mvnw verify -Dtaurus.test.requireDocker=true`, `npm run test:coverage`, `npm run build` e i validatori del catalogo.

### Fase 6: storico economico e assegnazioni

Parte quando la voce 12 aggiunge `MOVEMENTS`, `TRANSFERS` e `ASSIGNMENTS` alle sezioni disponibili.

- Scelta dell'esercizio iniziale nel dialogo e in `GET /context`, con i conti archiviati che la bloccano (`422 tenantExport.history.blocked`).
- Regole delle sezioni [Saldi iniziali e storico economico](#saldi-iniziali-e-storico-economico) e [Assegnazioni](#assegnazioni):
  - saldo al 1 gennaio dell'esercizio scelto;
  - riferimenti `MOV-{id}` e `TRF-{transfer_group}`;
  - aperture del riporto escluse;
  - quantità ancora in carico per le assegnazioni.
- Movimenti, trasferimenti e assegnazioni entrano nell'archivio ZIP della fase 3, dopo l'inventario, divisi per esercizio e poi per blocchi entro i limiti. Nei workbook successivi al primo i conti si indicano col nome e gli utenti con l'e-mail.
- Test: il confronto di andata e ritorno verifica anche i saldi alla data dell'esportazione, e ogni workbook dello ZIP è importabile così com'è.

### Punti di attenzione

- **Chiave di idempotenza.** Con `@RequestHeader("Idempotency-Key") UUID`, come in `OnboardingResource`, un header assente produce l'errore generico di Spring e non `tenantExport.idempotency.required`. L'header va letto come facoltativo e controllato nel servizio. Il conflitto confronta sezioni, esercizio e opzione delle date di nascita salvati sul job: il caricamento dell'importazione invece restituisce il job esistente senza confrontare la richiesta.
- **Movimenti con data futura.** Con le sole sei sezioni, un movimento datato dopo l'esportazione non entra nel saldo e non viene esportato. Il foglio `Istruzioni` lo dichiara con il conteggio.
- **Categorie di sistema.** Ogni tenant nasce con le categorie di sistema, come «Quote associative». Nel tenant di destinazione l'importazione le riusa per nome, ma va in conflitto se nell'origine ne è stata cambiata la direzione. Il test di andata e ritorno deve coprire questo caso.

## Decisioni rinviate

- Esportazione pseudonimizzata per ambienti di prova, con nomi ed e-mail sostituiti in modo non reversibile.
- Sezioni di sola consultazione (eventi, presenze, catalogo), fuori dal formato dell'importazione.
- Esportazione dei conti e delle categorie archiviati, che richiede una colonna di stato nei template.
- Neutralizzazione nel rapporto finanziario esistente: `FinanceReportService` scrive CSV e XLSX senza neutralizzare le formule. È un problema separato da questa specifica.

## Requisiti aperti

Nessuno: le decisioni sono raccolte nella sezione [Decisioni](#decisioni).
