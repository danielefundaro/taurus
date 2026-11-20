# Copia della preparazione e modelli riutilizzabili

Estende la [Preparazione operativa dell'evento](event-preparation-spec.md) con due comandi che riusano un piano già fatto. Le regole di valutazione, le conferme e i salvataggi della preparazione restano quelli della specifica di base; le occorrenze delle serie seguono [Eventi ricorrenti del calendario](recurring-calendar-events-spec.md).

## Stato del documento

ID catalogo: `event-preparation-reuse`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

La specifica di base ha deciso che preparazione, programma e materiali appartengono alla singola occorrenza. Una modifica del modello della serie non li sovrascrive e le nuove occorrenze non ereditano il piano. Copia e modelli sono stati rinviati ([Eventi ricorrenti](event-preparation-spec.md#eventi-ricorrenti), [Decisioni rinviate](event-preparation-spec.md#decisioni-rinviate)).

Le prove settimanali sono gli eventi più frequenti. Oggi l'amministratore ripete per ogni data profilo, requisiti, programma e materiali. L'archivista ricompone la stessa scaletta più volte.

Nel codice attuale:

- `EventPreparationService` salva configurazione, programma e materiali di un solo evento, con versioni indipendenti (`entity_version`, `program_version`, `materials_version`) e risposta `409 eventPreparation.versionConflict`;
- le occorrenze di una serie sono righe `calendar_event` con `series_id`, `series_exception` e `series_excluded`. L'unica operazione massiva sulle occorrenze future, la disponibilità della serie, non ha anteprima, limite né chiave di idempotenza;
- la creazione delle serie (`calendar.series.idempotencyKey`), l'importazione iniziale (`Idempotency-Key`) e i movimenti economici (`request_key`) hanno già un'idempotenza da imitare.

## Obiettivo

Due comandi distinti, entrambi espliciti e puntuali:

1. **Copia su altri eventi**: il piano di un evento viene copiato sulle occorrenze future di una serie o su eventi scelti.
2. **Modelli**: un piano si salva come modello con un nome («Prova settimanale», «Servizio processione», «Concerto») e si applica a uno o più eventi.

Entrambi mostrano prima un'anteprima di ciò che succederà a ogni evento, poi eseguono la copia in un'unica transazione.

## Principio: copia, non eredità

- La copia scrive nei piani di destinazione una fotografia del piano di origine. Dopo la copia i piani sono indipendenti: una modifica all'origine o al modello non si propaga.
- Non si salva alcun collegamento tra origine e destinazione, oltre alla ricevuta dell'operazione per audit e idempotenza.
- La copia non imposta `series_exception`, non modifica il modello della serie e non cambia dati, stato o visibilità degli eventi.
- Le nuove occorrenze create in seguito non ricevono il piano: per loro serve una nuova copia.

### Confine con la modifica massiva

La specifica di base esclude la «modifica massiva della preparazione di tutte le occorrenze di una serie». Questa specifica non la introduce:

- non esiste un comando che cambi un singolo campo, una riga o un requisito su più eventi;
- la copia sostituisce o crea aree intere (configurazione, programma, materiali), scelte prima di eseguirla;
- gli eventi coinvolti sono elencati nell'anteprima e sono al più 100 per comando;
- ogni evento conserva salvataggi e versioni propri, come prima.

## Fuori scope

- Propagazione automatica del piano alle occorrenze future o alle nuove occorrenze di una serie.
- Copia di conferme, hash e autori delle conferme: preventivo, presenze, «nessun movimento previsto», materiali.
- Copia di assegnazioni inventario, disponibilità, presenze, movimenti, compenso previsto e voci di costo.
- Unione riga per riga di programmi o materiali: l'unione avviene per area, non per riga.
- Modifica diretta del contenuto di un modello in una pagina dedicata: il modello si aggiorna da un evento.
- Modelli condivisi tra tenant, importazione o esportazione di modelli.
- Cronologia delle versioni dei modelli.
- Annullamento della copia.

## Cosa si copia

| Area | Si copia | Non si copia |
| --- | --- | --- |
| Configurazione | profilo, tutti i requisiti, partecipanti minimi, scadenze di disponibilità e materiali in minuti prima dell'inizio | conferme di preventivo, presenze e «nessun movimento», motivo della conferma, versioni |
| Programma | traccia, ordine, bis, durata prevista, note | voci di tracce cancellate; il nome salvato è ricalcolato dalla traccia corrente |
| Materiali | oggetto, quantità richiesta, note, ordine | assegnazione, conferma e relativo hash; righe di oggetti cancellati |

Le scadenze sono relative all'inizio dell'evento, quindi restano coerenti su date diverse.

Una riga esclusa dalla copia non fa fallire il comando: l'anteprima la elenca con il motivo. Una riga copiata che non supera la valutazione resta copiata e produce le normali criticità sull'evento di destinazione:

| Caso | Comportamento | Avviso nell'anteprima |
| --- | --- | --- |
| traccia cancellata logicamente | voce esclusa | `TRACK_DELETED` |
| traccia `DRAFT` | voce copiata | `TRACK_DRAFT` |
| traccia non `PUBLIC` su un evento `PUBLIC` | voce copiata | `TRACK_NOT_PUBLIC` |
| traccia rinominata dopo il salvataggio del modello | voce copiata con il nome corrente | `TRACK_RENAMED` |
| oggetto cancellato | riga esclusa | `ITEM_DELETED` |
| oggetto `TO_REPAIR` o `OUT_OF_SERVICE` | riga copiata | `ITEM_NOT_USABLE` |

I materiali copiati non hanno assegnazione né conferma. L'anteprima lo dice sempre quando l'area è scelta: «I materiali copiati vanno assegnati e confermati su ogni evento». Sugli eventi vicini alla scadenza dei materiali la valutazione diventa `BLOCKED` finché non si completa questo passo, ed è il comportamento atteso.

## Copia su altri eventi

### Origine

L'origine è un evento con il piano configurato, non cancellato e non escluso da una serie. Può essere passato: un concerto dell'anno precedente è una buona base. Un'origine senza piano risponde `400 eventPreparation.notConfigured`.

### Destinazioni

Si indica una sola delle due forme:

- **occorrenze future di una serie** (`seriesId`): occorrenze non cancellate, non escluse e non ancora iniziate, escluso l'evento di origine;
- **eventi scelti** (`eventIds`): eventi indicati uno per uno con il selettore paginato degli eventi futuri.

Un evento non trovato, cancellato, escluso, già iniziato o uguale all'origine non è un errore: l'anteprima lo mostra come `UNAVAILABLE` e l'esecuzione lo salta. Il motivo non viene distinto, così un identificativo estraneo non rivela nulla.

Il limite è di 100 eventi per comando. Oltre il limite il comando risponde `400 eventPreparation.copy.limit` con il parametro `maximum`, e la pagina invita a scegliere gli eventi. Una serie settimanale di un anno ha 52 occorrenze.

### Aree e dati esistenti

La richiesta indica le aree da copiare, almeno una tra `CONFIGURATION`, `PROGRAM` e `MATERIALS`, e una sola politica per i dati già presenti (`onExisting`):

- `SKIP`: l'area di un evento che ha già dati resta invariata;
- `REPLACE`: l'area viene sostituita per intero.

Un evento ha già dati in un'area quando:

- configurazione: il piano esiste;
- programma: ha almeno una voce attiva;
- materiali: ha almeno una riga attiva.

Le aree non scelte restano sempre invariate. Copiare il solo programma su un evento configurato ne conserva configurazione e materiali.

Un evento senza piano riceve programma e materiali solo se la richiesta comprende anche la configurazione. Altrimenti le aree risultano `NOT_CONFIGURED` e vengono saltate, come oggi il salvataggio del programma su un evento non configurato.

L'area `MATERIALS` richiede la funzionalità `INVENTORY`, come `PUT .../materials`: senza la funzionalità il comando risponde `403 tenantFeature.inventory.disabled`. La configurazione copiata segue la regola già applicata da `EventPreparationService.apply`: con un modulo spento i suoi requisiti restano quelli salvati sull'evento di destinazione.

La sostituzione dei materiali elimina logicamente anche le conferme delle righe sostituite. L'anteprima conta per ogni evento le conferme che andranno perse (`confirmationsLost`).

### Esiti per area

| Esito | Significato |
| --- | --- |
| `CREATE` | l'area è vuota e viene creata |
| `REPLACE` | l'area ha dati e la politica è `REPLACE` |
| `KEEP` | l'area ha dati e la politica è `SKIP` |
| `NOT_CONFIGURED` | programma o materiali su un evento senza piano, senza la configurazione tra le aree |
| `UNAVAILABLE` | evento non disponibile come destinazione |

### Anteprima e impronta

L'anteprima calcola gli esiti senza scrivere nulla e restituisce un'impronta (`fingerprint`): lo SHA-256 di un JSON canonico che contiene:

- origine e sue versioni: `entity_version`, `program_version` e `materials_version` dell'evento, oppure `entity_version` del modello;
- aree e politica;
- gli eventi di destinazione in ordine di identificativo, ciascuno con le versioni del suo piano o con l'assenza del piano.

L'esecuzione riceve la stessa richiesta con l'impronta e la ricalcola nella propria transazione. Se è diversa, perché origine o destinazioni sono cambiate dopo l'anteprima, risponde `409 eventPreparation.copy.versionConflict` senza scrivere nulla e la pagina propone una nuova anteprima. La chiave termina con `.versionConflict`, come prevede lo [standard degli errori](application-errors-standard.md#lo-stato-http) per le modifiche concorrenti.

### Esecuzione

- Una sola transazione per tutte le destinazioni: o la copia riesce su tutti gli eventi elencati, o non cambia nulla. Le aree `KEEP`, `NOT_CONFIGURED` e `UNAVAILABLE` non sono errori.
- Le versioni avanzano con un aggiornamento condizionale per area, come nei comandi singoli: ogni aggiornamento deve toccare esattamente i piani attesi, altrimenti la transazione si annulla con `409 eventPreparation.copy.versionConflict`.
- Un piano creato nel frattempo da un'altra richiesta viola il vincolo univoco su `event_id` e produce lo stesso `409`.
- Le righe sostituite sono eliminate logicamente prima dell'inserimento delle nuove, per rispettare gli indici univoci parziali sull'ordine.
- Gli inserimenti sono per insiemi (`INSERT … SELECT` dalle righe di origine per tutte le destinazioni), perché con le chiavi `IDENTITY` Hibernate non raggruppa gli inserimenti. Il volume massimo è di 100 eventi con 100 voci e 100 materiali, cioè circa 20.000 righe.
- Ogni evento modificato riceve le normali colonne di audit con l'autore del comando.

### Idempotenza e ricevuta

L'esecuzione richiede l'intestazione `Idempotency-Key` con un UUID, come l'importazione iniziale. La ricevuta dell'operazione salva autore, chiave e hash della richiesta:

- stessa chiave e stessa richiesta: risponde con l'esito salvato e `replayed: true`, senza rieseguire;
- stessa chiave con una richiesta diversa: `409 eventPreparation.idempotency.conflict`;
- intestazione assente o non valida: `400`, come per l'importazione iniziale.

La ricevuta è anche la traccia di audit dell'operazione: chi ha copiato, da dove, su quali eventi e con quale esito.

## Modelli di preparazione

### Contenuto

Un modello contiene sempre la configurazione completa e, se scelti al salvataggio, il programma e i materiali, con le stesse regole di [Cosa si copia](#cosa-si-copia). Ha un nome univoco nel tenant (da 1 a 100 caratteri, senza distinzione tra maiuscole e minuscole) e una descrizione facoltativa di al più 500 caratteri.

Un tenant ha al più 50 modelli attivi (`409 eventPreparation.template.limit`). Programma e materiali di un modello hanno al più 100 righe ciascuno, come quelli di un evento.

### Ciclo di vita

- **Salva come modello**: crea un modello dal piano di un evento configurato.
- **Aggiorna dal piano di questo evento**: sostituisce per intero il contenuto di un modello esistente, con la versione letta (`409 eventPreparation.template.versionConflict`).
- **Rinomina** nome e descrizione, con la versione letta.
- **Elimina**: eliminazione logica. Gli eventi a cui il modello è stato applicato non cambiano.

La pagina dell'evento è l'unico editor del contenuto: chi vuole cambiare un modello lo applica a un evento, modifica il piano e lo salva di nuovo sul modello.

### Applicazione

Applicare un modello è una copia con origine il modello: stesse destinazioni, aree, politiche, anteprima, impronta, limite e idempotenza. Le aree offerte sono quelle che il modello contiene.

Il percorso principale è il piano non ancora configurato: accanto alla scelta del profilo la pagina propone **Parti da un modello**, che apre l'anteprima su quel solo evento.

## Ruoli e autorizzazioni

| Operazione | Super Admin | Admin | Direttivo | Archivista | Tesoriere | Utente | Utente esterno |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Copiare tutte le aree da un evento | sì | sì | sì | no | no | no | no |
| Copiare il solo programma da un evento | sì | sì | sì | sì | no | no | no |
| Vedere, creare, aggiornare ed eliminare modelli | sì | sì | sì | no | no | no | no |
| Applicare un modello | sì | sì | sì | no | no | no | no |

Gestori del tenant sono i ruoli di `RoleGroups.TENANT_MANAGERS`, gli stessi dei comandi della preparazione.

L'archivista può già salvare il programma di ogni evento. Può quindi copiarlo, ma con le sole aree `PROGRAM` e con un evento come origine. Altre aree o un modello come origine rispondono `403 eventPreparation.copy.area.forbidden`. La sua anteprima contiene soltanto dati del programma: niente materiali, conferme o configurazione.

Tutte le operazioni:

- richiedono la funzionalità `EVENT_PREPARATION` e i flag `application.event-preparation.enabled` e `application.event-preparation.reuse.enabled`;
- usano lo schema del tenant attivo: tracce, oggetti, serie ed eventi di altri tenant non esistono per la query;
- non accettano tenant, ruolo o autore dal client.

## Modello dati

Migrazione tenant `yyyyMMddHHmmss_event_preparation_reuse.xml`, inclusa in `tenant-master.xml`. Tutte le tabelle hanno le colonne di `TenantAuditedEntity` (`deleted`, `insert_*`, `edit_*`, `entity_version`), tranne la ricevuta, che non si modifica.

### `calendar_event_preparation_template`

| Campo | Regola |
| --- | --- |
| `id` | chiave primaria |
| `name` | da 1 a 100 caratteri; indice univoco su `lower(name)` tra le righe non cancellate |
| `description` | facoltativa, al più 500 caratteri |
| `profile` | `PERFORMANCE`, `REHEARSAL`, `OTHER` |
| requisiti, partecipanti minimi, scadenze | stesse colonne e vincoli di `calendar_event_preparation` |
| `includes_program`, `includes_materials` | aree contenute nel modello |

### `calendar_event_preparation_template_program_entry`

Stesse colonne di `calendar_event_program_entry` con `template_id` al posto di `event_id`: traccia, ordine, bis, durata, note e nome salvato. Indice univoco parziale sull'ordine tra le righe attive.

### `calendar_event_preparation_template_material`

`template_id`, `item_id`, `required_quantity`, `notes`, `display_order`. Nessuna assegnazione e nessuna conferma. Indice univoco parziale sull'ordine tra le righe attive.

### `calendar_event_preparation_copy`

Ricevuta delle operazioni di copia e di applicazione dei modelli.

| Campo | Regola |
| --- | --- |
| `id` | chiave primaria |
| `source_event_id`, `source_template_id` | uno solo valorizzato, con vincolo di controllo |
| `series_id` | facoltativo, se le destinazioni sono le occorrenze di una serie |
| `areas` | aree scelte |
| `on_existing` | `SKIP` o `REPLACE` |
| `target_count`, `created_count`, `replaced_count`, `kept_count`, `skipped_count` | riepilogo dell'esito |
| `result` | `jsonb` con gli esiti per evento, al più 100 elementi, per rispondere alle ripetizioni |
| `requested_by`, `requested_at` | autore e istante |
| `idempotency_key`, `request_hash` | vincolo univoco su (`requested_by`, `idempotency_key`) |

Le chiavi esterne non hanno cancellazione a cascata. La ricevuta non contiene note, nomi di tracce o di oggetti: il riepilogo per evento ne riporta solo identificativi ed esiti.

Non c'è backfill: i piani esistenti restano come sono.

## API REST

```text
POST   /api/event-preparation/copies/preview
POST   /api/event-preparation/copies
GET    /api/event-preparation/templates
GET    /api/event-preparation/templates/{id}
POST   /api/event-preparation/templates
PUT    /api/event-preparation/templates/{id}/content
PATCH  /api/event-preparation/templates/{id}
DELETE /api/event-preparation/templates/{id}
```

In `SecurityConfiguration` le due rotte delle copie ammettono i gestori del tenant e l'archivista, quelle dei modelli i soli gestori; segue `/api/event-preparation/**` con `denyAll`. Le annotazioni `@PreAuthorize` delle risorse restano allineate alle regole HTTP, come per la preparazione. Tutte le risposte usano `Cache-Control: no-store`.

### Richiesta di copia

```json
{
  "source": { "eventId": 41 },
  "targets": { "seriesId": 7 },
  "areas": ["CONFIGURATION", "PROGRAM", "MATERIALS"],
  "onExisting": "SKIP",
  "fingerprint": "9f2c…"
}
```

- `source` contiene `eventId` oppure `templateId`.
- `targets` contiene `seriesId` oppure `eventIds`.
- `fingerprint` serve solo all'esecuzione.

### Risposta dell'anteprima

```json
{
  "fingerprint": "9f2c…",
  "source": { "kind": "EVENT", "id": 41, "name": "Prova settimanale", "programEntries": 12, "materials": 4 },
  "summary": { "targets": 11, "create": 8, "replace": 0, "keep": 3, "unavailable": 0 },
  "targets": [
    {
      "eventId": 52,
      "name": "Prova settimanale",
      "startDate": "2026-12-17T21:00:00+01:00",
      "state": "COMPLETE",
      "outcomes": { "CONFIGURATION": "CREATE", "PROGRAM": "CREATE", "MATERIALS": "CREATE" },
      "warnings": [{ "code": "TRACK_NOT_PUBLIC", "count": 1 }],
      "confirmationsLost": 0
    }
  ],
  "excludedRows": [{ "code": "TRACK_DELETED", "label": "3. Inno", "count": 1 }]
}
```

La risposta dell'esecuzione ha la stessa forma senza `fingerprint`, con `operationId` e `replayed`.

### Errori

| Chiave | HTTP | Quando si verifica | Parametri |
| --- | --- | --- | --- |
| `eventPreparation.copy.source.invalid` | 400 | origine assente o indicata in entrambe le forme | — |
| `eventPreparation.copy.targets.required` | 400 | destinazioni assenti, vuote o indicate in entrambe le forme | — |
| `eventPreparation.copy.areas.required` | 400 | nessuna area scelta | — |
| `eventPreparation.copy.limit` | 400 | più di 100 eventi di destinazione | `maximum` |
| `eventPreparation.copy.fingerprint.required` | 400 | esecuzione senza impronta | — |
| `eventPreparation.copy.area.forbidden` | 403 | archivista con aree diverse dal programma o con un modello come origine | — |
| `eventPreparation.copy.series.notFound` | 404 | serie inesistente o cancellata | — |
| `eventPreparation.copy.versionConflict` | 409 | origine o destinazioni cambiate dopo l'anteprima | — |
| `eventPreparation.idempotency.conflict` | 409 | chiave di idempotenza già usata per una richiesta diversa | — |
| `eventPreparation.template.notFound` | 404 | modello inesistente o eliminato | — |
| `eventPreparation.template.name.required` | 400 | nome vuoto | — |
| `eventPreparation.template.name.invalid` | 400 | nome oltre 100 caratteri | `maximum` |
| `eventPreparation.template.description.invalid` | 400 | descrizione oltre 500 caratteri | `maximum` |
| `eventPreparation.template.nameExists` | 409 | esiste già un modello attivo con lo stesso nome | — |
| `eventPreparation.template.limit` | 409 | il tenant ha già 50 modelli attivi | `maximum` |
| `eventPreparation.template.versionConflict` | 409 | modello cambiato dopo la lettura | — |

Le chiavi esistenti valgono anche qui: `eventPreparation.event.notFound` per un'origine inesistente, `eventPreparation.notConfigured` per un'origine senza piano. Le nuove chiavi entrano nel catalogo dello [standard degli errori](application-errors-standard.md#preparazione-evento) con i messaggi del frontend.

## Interfaccia

### Pagina dell'evento

Per i gestori, la sezione **Preparazione operativa** ha un menu **Riusa la preparazione** con:

- **Copia su altri eventi…**;
- **Salva come modello…** e, se esistono modelli, **Aggiorna un modello…**;
- **Applica un modello…**.

Per l'archivista la sezione **Programma** ha il solo comando **Copia il programma su altri eventi…**.

Con il piano non configurato, la configurazione guidata propone **Parti da un modello** accanto alla scelta del profilo.

### Dialogo di copia

1. **Destinazioni**: per un evento di una serie, la scelta tra «Occorrenze future della serie (N)» ed «Eventi scelti», con il selettore paginato degli eventi futuri.
2. **Cosa copiare**: le aree come caselle e la politica «Se l'evento ha già dati: lascia invariato / sostituisci», con «lascia invariato» preselezionato.
3. **Anteprima**: una riga per evento con data, nome, esito di ogni area come etichetta testuale («Nuovo», «Sostituito», «Invariato», «Da configurare», «Non disponibile») e avvisi espandibili, più il riepilogo («11 eventi: 8 nuovi piani, 3 invariati»). Ogni riga si può escludere: l'esclusione rifà l'anteprima con l'elenco esplicito degli eventi.

Il comando finale riporta il numero di eventi che cambiano («Copia su 8 eventi»). Se almeno un'area viene sostituita, la conferma usa la variante distruttiva e dice quante aree e quante conferme dei materiali andranno perse. Al `409` il dialogo propone una nuova anteprima, senza perdere le scelte fatte.

Dopo l'esecuzione il dialogo mostra l'esito e, se la pagina aperta è tra le destinazioni, la ricarica.

### Pagina dei modelli

La rotta `/calendar/preparation-templates`, solo per i gestori, elenca i modelli con nome, descrizione, profilo, numero di voci e materiali, data e autore dell'ultimo aggiornamento. Comandi: **Rinomina**, **Elimina** con conferma, **Applica a eventi…**, che apre il dialogo di copia con il modello come origine. Il dettaglio mostra il contenuto in sola lettura, con le tracce e gli oggetti non più disponibili segnalati.

### Accessibilità

- Il dialogo è una sequenza di passi con titolo, focus sul primo campo di ogni passo e ritorno del focus al comando di apertura.
- Gli esiti dell'anteprima sono testo, non solo colore.
- Esito e conflitti sono annunciati nella live region `polite` della pagina.
- Il dialogo è utilizzabile a 320 px e da tastiera, compresa l'esclusione delle righe.

## Notifiche

La copia non produce una notifica per evento: ogni operazione riuscita ne produce al più due, aggregate.

| Notifica | Destinatari | Titolo e descrizione |
| --- | --- | --- |
| operazione eseguita | gestori del tenant | «Evento: preparazione copiata» · «Mario Rossi ha copiato la preparazione dell'evento “Prova settimanale” su 8 eventi.»; per un modello «Evento: modello applicato» · «Mario Rossi ha applicato il modello “Prova settimanale” a 8 eventi.» |
| programma cambiato | utenti disponibili su almeno un evento futuro, non `DRAFT`, il cui programma è stato creato o sostituito | «Evento: programma aggiornato» · «Il programma dell'evento “Prova settimanale” del 17/12/2026 è stato aggiornato.» oppure «Il programma di 8 eventi è stato aggiornato, a partire dall'evento “Prova settimanale” del 17/12/2026.» |

Le chiavi sono `event-preparation-copy:{operationId}:COPIED` e `event-preparation-copy:{operationId}:PROGRAM_UPDATED`. Una ripetizione idempotente non pubblica nulla. Le notifiche passano dall'outbox nella transazione del comando e seguono lo [stile editoriale](notification-editorial-style.md).

I materiali copiati non hanno assegnatari, quindi la copia non invia `MATERIALS_UPDATED`.

## Osservabilità

- Il contatore esistente `taurus_event_preparation_command_total{area,outcome}` riceve le aree `copy` e `template`.
- Nuovo `taurus_event_preparation_copy_targets{source}`, una distribuzione del numero di eventi per operazione, con `source=event|template`.
- Log `event_preparation_copy` con `operationId`, sorgente (`event` o `template`) e identificativo, aree, politica, numero di eventi per esito, `replayed`, esito e `actorHash`.
- Log `event_preparation_template` con azione (`create`, `update`, `rename`, `delete`), identificativo, esito e `actorHash`.

Log e metriche non contengono nomi di modelli, note, nomi di tracce o di oggetti.

## Prestazioni

- L'anteprima legge con un numero fisso di query, al più 10, qualunque sia il numero di eventi: destinazioni, piani, righe esistenti e conferme dei materiali, righe dell'origine, tracce e oggetti richiamati.
- L'esecuzione aggiunge un numero fisso di scritture per area, indipendente dal numero di eventi.
- Obiettivi su PostgreSQL con 100 eventi, 100 voci e 100 materiali: anteprima con p95 sotto 500 ms, esecuzione sotto 3 secondi.
- La misura va fatta in `EventPreparationReuseIT`. Se l'esecuzione supera l'obiettivo, si riduce il limite di eventi prima di introdurre un'elaborazione asincrona.

## Sicurezza e privacy

- I DTO sono costruiti per ruolo: l'archivista non riceve materiali, configurazione o conferme, nemmeno nell'anteprima.
- Note e descrizioni sono testo non fidato: validate, mai interpretate come HTML.
- La ricevuta conserva l'autore come le altre colonne di audit e nessun altro dato personale.
- L'impronta non è un segreto né una firma: impedisce solo di eseguire su dati diversi da quelli mostrati.

## Strategia di test

### Backend

- `EventPreparationReuseServiceTest`: esiti per area con `SKIP` e `REPLACE`, evento senza piano con e senza configurazione, righe escluse e avvisi, assegnazioni e conferme mai copiate, nome salvato ricalcolato, modulo `INVENTORY` spento, limite di 100 eventi, limiti dei modelli, archivista con le sole aree consentite, notifiche aggregate e assenti in una ripetizione.
- `EventPreparationReuseIT` su PostgreSQL:
  - occorrenze future di una serie con eventi cancellati, esclusi e iniziati;
  - impronta superata dopo l'anteprima;
  - piano creato da un'altra richiesta durante l'esecuzione;
  - transazione annullata per intero;
  - ripetizione idempotente e chiave con richiesta diversa;
  - due tenant con identificativi uguali;
  - numero fisso di query e obiettivi di prestazione;
  - nessun `series_exception` impostato.
- `EventPreparationReuseSecurityConfigurationTest`: matrice ruolo per endpoint, `denyAll` sul resto di `/api/event-preparation/**`, `no-store`.

### Frontend

- Dialogo di copia: passi, scelta delle destinazioni, anteprima con esiti e avvisi, esclusione di una riga, conferma distruttiva, `409` con nuova anteprima, ricarica della pagina quando è tra le destinazioni.
- Pagina dei modelli: elenco, rinomina con conflitto, eliminazione, dettaglio con tracce e oggetti non disponibili.
- Configurazione guidata con **Parti da un modello**.
- Archivista con il solo comando del programma.
- Tastiera, live region e layout a 320 px.

### Collaudo manuale

Da aggiungere al [runbook di test](runbook-test.md) quando la voce passa a `planned`: copia su una serie reale di staging, applicazione di un modello a un evento nuovo, verifica delle notifiche aggregate.

## Criteri di accettazione

1. La copia crea o sostituisce soltanto le aree scelte e lascia invariate le altre.
2. Conferme, assegnazioni, disponibilità, presenze e dati economici non vengono mai copiati.
3. Dopo la copia origine e destinazioni sono indipendenti: nessuna modifica successiva si propaga.
4. Nessuna copia imposta `series_exception` o modifica la serie.
5. L'anteprima mostra per ogni evento l'esito di ogni area, gli avvisi e le conferme che andranno perse.
6. L'esecuzione rifiuta con `409` un'origine o una destinazione cambiata dopo l'anteprima.
7. L'esecuzione è atomica: in caso di errore nessun evento cambia.
8. La stessa chiave di idempotenza non esegue due volte la copia.
9. Gli eventi di destinazione sono al più 100 e solo futuri.
10. Tracce e oggetti cancellati sono esclusi con il motivo; tracce o oggetti non utilizzabili sono copiati e valutati normalmente.
11. I modelli hanno nome univoco nel tenant, limite di 50 e versioni proprie.
12. Applicare un modello segue le stesse regole della copia.
13. L'archivista copia soltanto il programma e non riceve altri dati.
14. Ogni operazione produce al più due notifiche aggregate.
15. Nessuna query attraversa lo schema del tenant attivo.
16. Anteprima ed esecuzione rispettano il numero fisso di query e gli obiettivi di prestazione.
17. Il flag `application.event-preparation.reuse.enabled` spento nasconde i comandi e rende le API non raggiungibili, senza toccare i dati.

## Adozione e compatibilità

- Il flag globale `application.event-preparation.reuse.enabled` vale `false` in `application.yml` e si attiva prima in staging. Le risorse sono registrate solo con il flag acceso, come quelle della preparazione.
- La migrazione aggiunge tabelle e non modifica quelle esistenti. I comandi singoli della preparazione non cambiano contratto.
- Rollback: spegnere il flag. Modelli e ricevute restano nelle tabelle; i piani copiati sono normali piani di evento.

## Decisioni rinviate

- Mantenere l'assegnazione dei materiali quando è ancora attiva e copre la data dell'evento di destinazione.
- Modello predefinito di una serie, applicato su richiesta alle nuove occorrenze.
- Modelli consultabili e applicabili dall'archivista per il solo programma.
- Unione riga per riga dei programmi.

## Requisiti aperti

- Confermare i limiti di 100 eventi per comando e 50 modelli per tenant con le associazioni che usano le serie.
- Confermare che l'archivista possa copiare il programma su eventi di cui non vede la configurazione.
