# Convocazioni nominali e organico per parte

Per ogni evento o serie si indica chi è convocato: tutta l'associazione, alcune sezioni strumentali o singole persone. Si può anche fissare l'organico richiesto per strumento, per esempio 4 clarinetti e 2 trombe. Richieste di disponibilità, notifiche, promemoria, dashboard, preparazione e statistiche considerano i convocati.

## Stato del documento

ID catalogo: `event-convocations`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

Le sei fasi del [piano di sviluppo](#piano-di-sviluppo) sono state sviluppate il 2026-11-23. Le sezioni che seguono descrivono il comportamento realizzato; [Contesto](#contesto) e [Stato del codice](#stato-del-codice) conservano la situazione di partenza, e le differenze dalla bozza sono in [Scelte dello sviluppo](#scelte-dello-sviluppo).

## Contesto

Prima di questa funzionalità ogni evento si rivolge a tutta l'associazione. Chi deve rispondere si deduce dai ruoli: `ROLE_USER` per gli eventi `COMPLETE`, più `ROLE_USER_EXTERNAL` per quelli `PUBLIC`.

Una banda però lavora spesso per sottoinsiemi: prove di sezione, servizi con organico ridotto, piccoli gruppi. Per questi eventi, senza convocazioni:

- la dashboard conta come «risposte mancanti» persone che non dovevano rispondere;
- la preparazione confronta il totale dei disponibili con un minimo unico. Non sa dire «mancano 2 trombe», solo «mancano 3 persone»;
- le notifiche di pubblicazione arrivano a tutti.

La [Preparazione operativa dell'evento](event-preparation-spec.md) mette convocazioni nominali e organico per parte tra le decisioni rinviate. La [Dashboard operativa](operational-dashboard-spec.md) chiede di sostituire l'euristica delle risposte mancanti con un pubblico invitato esplicito, quando gli eventi si rivolgeranno a sottoinsiemi di utenti.

### Stato del codice

**Eventi, serie e visibilità**

- `calendar_event` non ha pubblico, tipo o organico. La visibilità dipende solo dallo stato:
  - `ROLE_USER` vede `COMPLETE` e `PUBLIC`;
  - `ROLE_USER_EXTERNAL` vede `PUBLIC`;
  - gestori e archivista vedono tutto.
- Le occorrenze di una serie copiano dal modello nome, descrizione, stato, luogo, promemoria, orari, compenso e costi. Una modifica della serie vale da un'occorrenza in poi e non tocca le eccezioni.

**Chi deve rispondere**

- La regola degli attesi è ripetuta in tre punti:
  - `CalendarOperationProvider` (`CALENDAR_RESPONSES_MISSING` e `CALENDAR_AVAILABILITY_REQUIRED`);
  - `PreparationSnapshot.Participants.expected()`;
  - `calendar-events.component.ts`.

  Le [statistiche delle presenze](attendance-statistics-spec.md) la raccolgono in `EventAudienceResolver`.

**Disponibilità e presenze**

- La disponibilità si risponde solo per sé, senza scadenza applicata, e una nuova risposta sovrascrive la precedente.
- La presenza è un registro indipendente dalla disponibilità, salvato dai gestori.

**Notifiche e promemoria**

- Le notifiche di calendario usano i pubblici `ROLE`, `USER`, `ALL_ACTIVE_USERS` ed `EXCLUDED_USER`. Un evento creato `PUBLIC` notifica tutto il tenant. Nessun job chiede ai soci di rispondere.
- I promemoria Web Push riguardano l'inizio dell'evento e solo chi ha risposto `AVAILABLE`.

**Strumenti e organico**

- `user_instrument` ammette più strumenti per socio, ordinati, senza uno strumento principale.
- L'organico della banda introdotto dall'[editor di scrittura musicale](music-writing-editor-spec.md) è l'ordine degli strumenti (`instrument.ensemble_position`), senza quantità.
- La famiglia strumentale (`InstrumentFamily`) si ricava dal nome dello strumento e non è memorizzata.
- Non esiste un'entità «sezione».

**Preparazione, compensi e feed**

- La preparazione ha `minimum_available_participants` e un controllo `INSTRUMENT_NOT_COVERED`, dichiarato «una stima, non un organico».
- I [compensi ai presenti](event-payout-shares-spec.md) dipendono solo dalle presenze.
- Il [feed del calendario](external-calendar-feed-spec.md) non filtra per utente. Le tombstone sono per pubblico, non per utente.

## Obiettivo

1. Indicare per evento e per serie se la convocazione è generale o selettiva e, se selettiva, per quali strumenti e persone.
2. Conservare l'elenco nominale dei convocati, con lo strumento per cui ciascuno è convocato.
3. Indicare l'organico richiesto per strumento e confrontarlo con disponibilità e presenze.
4. Far considerare i convocati a dashboard, preparazione, notifiche, promemoria e statistiche.
5. Lasciare invariato il comportamento degli eventi esistenti e di quelli con convocazione generale.

## Fuori scope

- Eventi riservati: un evento resta visibile secondo il suo stato, anche ai non convocati.
- Feed del calendario personale filtrato per convocazione: richiede tombstone per utente, come il feed dei soli eventi per cui si è disponibili. Le due evoluzioni vanno progettate insieme.
- Assegnazione di una parte musicale a una persona (primo clarinetto, seconda tromba): il [catalogo](track-parts-workspace-spec.md) collega parti e strumenti, non persone.
- Risposta del socio per conto d'altri, scadenze vincolanti, conferma della convocazione distinta dalla disponibilità.
- Cambiamenti alla ripartizione dei compensi.

## Terminologia

- **Convocazione generale**: l'evento si rivolge a tutti, con la regola attuale. È il valore di tutti gli eventi esistenti.
- **Convocazione selettiva**: l'evento si rivolge ai convocati.
- **Criteri**: strumenti e persone indicati dal gestore, più eventuali esclusioni.
- **Convocati**: l'elenco nominale risultante dai criteri, salvato sull'evento.
- **Strumento di convocazione**: lo strumento per cui una persona è convocata a quell'evento.
- **Organico richiesto**: numero di persone richieste per strumento. In questa specifica «parte» indica lo strumento. Le parti numerate (1°, 2°) sono rinviate.
- **Sezione**: l'insieme dei soci che suonano uno strumento. Le famiglie strumentali sono solo una scorciatoia dell'interfaccia per selezionare più strumenti.

## Decisioni

| Aspetto | Decisione |
| --- | --- |
| Attivazione | Nuova funzionalità tenant `EVENT_CONVOCATIONS`, dipendente da `CALENDAR` |
| Funzionalità spenta | Tutti gli eventi si comportano come convocazione generale; criteri, convocati e organico restano salvati |
| Gestione | Super Admin, Admin e Direttivo (`TENANT_MANAGERS`), come il registro delle presenze |
| Criteri | Strumenti, persone e persone escluse |
| Convocati | Elenco salvato al momento della modifica dei criteri, non ricalcolato da solo |
| Nuovi soci | Non convocati automaticamente; l'evento indica quanti soci corrispondono ai criteri senza essere convocati e offre **Aggiorna convocati** |
| Più strumenti | Il socio è convocato se uno dei suoi strumenti è tra i criteri; lo strumento di convocazione è il primo che corrisponde, modificabile dal gestore |
| Utenti esterni | Convocabili solo sugli eventi `PUBLIC`, che sono gli unici che vedono |
| Non convocati | Vedono l'evento come oggi, segnato «Non convocato»; possono dichiarare la disponibilità, che il gestore vede a parte e non entra nell'organico finché non li convoca |
| Visibilità | Invariata, legata allo stato |
| Organico | Facoltativo, per strumento, su evento e serie |
| Serie | Criteri e organico sul modello della serie, applicati alle occorrenze con le regole di propagazione esistenti |
| Compensi | Invariati: contano le presenze, anche di chi non era convocato |
| Feed | Invariato in questa versione |
| Attesi della convocazione generale | Soci con `ROLE_USER` per gli eventi `COMPLETE` e `PUBLIC`, più gli utenti esterni per quelli `PUBLIC`; Super Admin, Admin, Direttivo e archivista senza `ROLE_USER` non sono attesi |
| Query della dashboard | I convocati si contano nelle query di riepilogo delle risposte che esistono già; la voce dell'organico aggiunge una sola query; il limite sale da 15 a 16 |

Sono confermati la disponibilità dei non convocati, l'assenza di convocazione automatica per i nuovi soci e la gestione delle convocazioni da parte del Direttivo. La regola degli attesi è quella che oggi usano il conteggio dei gestori, la preparazione e il calendario: cambia soltanto la voce personale della dashboard, che non compare più a chi gestisce il tenant senza `ROLE_USER`.

## Autorizzazioni e tenant

| Operazione | Super Admin | Admin | Direttivo | Archivista | Tesoriere | Utente | Utente esterno |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Modificare criteri, convocati e organico | sì | sì | sì | no | no | no | no |
| Vedere convocati e copertura dell'organico | sì | sì | sì | no | no | no | no |
| Sapere se si è convocati e per quale strumento | sì | sì | sì | sì | sì | sì | sì |

L'archivista modifica gli eventi ma non le persone coinvolte. È la stessa separazione che gli toglie il registro delle presenze.

Gli utenti non ricevono l'elenco degli altri convocati. Ogni query lavora nello schema del tenant attivo e verifica che strumenti e persone appartengano al tenant.

## Modello dati

Migrazione tenant `20261123100001_event_convocations.xml`, inclusa in `tenant-master.xml`. Migrazione pubblica `20261123100000_tenant_event_convocations_flag.xml`, con la colonna `public.tenant.event_convocations_enabled`, predefinita `false`.

### Modalità

`calendar_event` e `calendar_event_series` ricevono `convocation_mode VARCHAR(16) NOT NULL DEFAULT 'ALL'`, con valori `ALL` e `SELECTED`. Gli eventi e le serie esistenti restano `ALL`.

Ricevono anche `convocation_version BIGINT NOT NULL DEFAULT 0`, la `version` delle API. La convocazione ha una versione propria, perché le risposte dei soci fanno avanzare quella dell'evento: con una versione sola, ogni risposta arrivata durante la modifica farebbe fallire il salvataggio del gestore.

### Criteri

`calendar_event_convocation_rule` e `calendar_event_series_convocation_rule`:

| Campo | Regola |
| --- | --- |
| `event_id` o `series_id` | FK in cascata |
| `rule_type` | `INSTRUMENT`, `USER`, `EXCLUDED_USER` |
| `instrument_id` | obbligatorio per `INSTRUMENT` |
| `user_id` | obbligatorio per `USER` ed `EXCLUDED_USER` |
| campi di audit | eliminazione logica |

Unicità parziale sulle righe attive per tipo e riferimento. Al più 200 criteri per evento o serie.

### Convocati

`calendar_event_invitee`:

| Campo | Regola |
| --- | --- |
| `event_id` | FK |
| `user_id` | FK verso `app_user` |
| `instrument_id` | strumento di convocazione, facoltativo |
| `instrument_overridden` | vero se scelto a mano dal gestore |
| `origin` | `INSTRUMENT` o `USER` |
| `invited_at`, `invited_by` | istante e autore della convocazione |
| `notified_at` | istante della notifica di convocazione, se inviata |
| campi di audit | eliminazione logica |

Indice unico parziale `(event_id, user_id)` sulle righe attive. Indice `(user_id, event_id)` sulle righe attive, per il calendario personale e le statistiche.

Le serie non hanno convocati propri: li hanno le occorrenze.

### Organico richiesto

`calendar_event_staffing` e `calendar_event_series_staffing`:

| Campo | Regola |
| --- | --- |
| `event_id` o `series_id` | FK in cascata |
| `instrument_id` | FK verso `instrument` |
| `required_count` | intero da 1 a 99 |

Unicità `(event_id, instrument_id)` e `(series_id, instrument_id)`. Al più 100 righe.

### Pubblico delle notifiche

`NotificationAudienceType` riceve `EVENT_INVITEES`, con valore l'identificativo dell'evento. Il vincolo di controllo di `notification_outbox_audience` va aggiornato. Al momento della consegna, `NotificationRecipientResolver` risolve i convocati attivi e non eliminati dell'evento.

## Risoluzione dei convocati

Con `convocation_mode = SELECTED`, i convocati si calcolano così:

1. utenti attivi e non eliminati con almeno uno strumento tra i criteri `INSTRUMENT`;
2. più gli utenti dei criteri `USER`;
3. meno gli utenti dei criteri `EXCLUDED_USER`;
4. limitati ai ruoli partecipanti: `ROLE_USER` per gli eventi `COMPLETE`, più `ROLE_USER_EXTERNAL` per quelli `PUBLIC`.

Un criterio `USER` su un utente che non vedrebbe l'evento, o non attivo, è un errore (`422 calendar.convocation.audienceInvalid`), non un'esclusione silenziosa. Per gli eventi in `DRAFT` la verifica si fa alla pubblicazione: il passaggio a `COMPLETE` o `PUBLIC` rifiuta i criteri incompatibili con la stessa chiave.

La risoluzione avviene nella stessa transazione della modifica dei criteri o del comando **Aggiorna convocati**:

- i nuovi convocati ricevono una riga;
- chi non corrisponde più viene eliminato logicamente;
- chi resta convocato conserva la riga, compreso lo strumento scelto a mano.

Il passaggio da `SELECTED` ad `ALL` elimina logicamente i convocati e conserva i criteri, per un eventuale ritorno.

### Strumento di convocazione

Per chi è convocato tramite strumenti, lo strumento di convocazione è il primo dei suoi strumenti, nell'ordine del profilo, che compare tra i criteri. Per chi è convocato per nome, è il suo primo strumento, o nessuno. Il gestore può cambiarlo, scegliendo tra gli strumenti del socio o un altro strumento del tenant.

### Soci che corrispondono ai criteri

La lettura della convocazione calcola quanti utenti corrispondono oggi ai criteri ma non sono convocati, e viceversa. Il dettaglio dell'evento lo mostra («2 soci corrispondono ai criteri ma non sono convocati») con il comando **Aggiorna convocati**. Nessun ricalcolo avviene da solo, perché aggiungere o togliere persone genera notifiche.

## Effetti sulle altre aree

### Chi deve rispondere

`EventAudienceResolver` diventa l'unica regola degli attesi:

- convocazione `ALL`: la regola attuale del conteggio dei gestori, della preparazione e del calendario, descritta nelle [decisioni](#decisioni);
- convocazione `SELECTED`: i convocati.

Il frontend del calendario smette di ripetere la regola. Il DTO dell'evento espone per l'utente corrente `expectedToRespond`, `convoked` e lo strumento di convocazione.

### Disponibilità

- La risposta resta quella attuale, per sé, `AVAILABLE` o `UNAVAILABLE`.
- Un non convocato può rispondere. La risposta non entra negli attesi né nell'organico e il gestore la vede tra i «Disponibili non convocati», con il comando **Convoca**.
- Togliere una persona dai convocati non cancella la sua risposta, che resta un suo dato. Il promemoria Web Push di quella persona viene cancellato, perché non è più attesa. Una modifica dell'evento ripianifica il promemoria di ogni disponibile: la consegna salta quello di chi è stato tolto, con motivo `NOT_INVITED`.

### Notifiche

Seguono lo [stile editoriale delle notifiche](notification-editorial-style.md), con ambito `Evento`.

| Momento | Convocazione generale | Convocazione selettiva |
| --- | --- | --- |
| creazione o passaggio a stato visibile | come oggi | convocati (`EVENT_INVITEES`) e gestori; non tutto il tenant |
| convocati aggiunti su un evento visibile | — | `Evento: convocazione` ai nuovi convocati |
| convocati tolti su un evento visibile | — | `Evento: convocazione annullata` a chi è stato tolto |
| modifiche di data, luogo o stato | come oggi | convocati e chi ha risposto `AVAILABLE` |

Esempi:

- `Evento: convocazione` · «Sei convocato a “Concerto di primavera” del 12/04/2027 per Clarinetto.»
- `Evento: convocazione annullata` · «Non sei più convocato a “Concerto di primavera” del 12/04/2027.»

Le operazioni sulla serie producono una sola notifica per persona, per esempio «Sei convocato a 8 eventi della serie “Prove di sezione”.»

La chiave di deduplicazione evita doppioni nelle riprese della consegna. Chi riceve lo stesso testo condivide una riga dell'outbox, perché 200 convocati non producano 200 righe, e la chiave contiene i destinatari e l'istante della convocazione:

- `convocation:{eventId}:{destinatari}:{invitedAt}` e `convocation-cancelled:…` per un evento;
- `convocation-series:{seriesId}:{testo}:{destinatari}:{invitedAt}` e `convocation-series-cancelled:…` per più eventi di una serie.

Tre casi particolari:

- la creazione di un evento visibile avvisa già i convocati, che non ricevono anche «convocazione»;
- in bozza nessuno viene avvisato. Alla pubblicazione l'avviso raggiunge tutti i convocati, e un ritorno in bozza azzera `notified_at` perché la pubblicazione successiva li avvisi di nuovo;
- chi viene tolto riceve l'annullamento solo se aveva ricevuto la convocazione.

### Dashboard operativa

- `CALENDAR_RESPONSES_MISSING` e `CALENDAR_AVAILABILITY_REQUIRED` usano gli attesi di `EventAudienceResolver`. La voce personale compare solo agli attesi. I convocati si contano dentro le query di riepilogo delle risposte che esistono già, senza query in più.
- Nuova voce `CALENDAR_STAFFING_INCOMPLETE` per `TENANT_MANAGERS`: eventi nella finestra di `calendar-look-ahead-days` con organico richiesto non coperto dai disponibili. Il percorso è `/calendar?attention=staffing-incomplete`, come per le altre voci del calendario.
  - Severità `WARNING`, `DANGER` nelle ultime 24 ore, come le risposte mancanti.
  - Gli eventi già contati dalla preparazione con `AVAILABILITY_INCOMPLETE` non si ripetono, con la stessa deduplicazione delle risposte mancanti.

### Preparazione

- I partecipanti attesi sono quelli di `EventAudienceResolver`.
- Con organico richiesto, il controllo `AVAILABILITY_INCOMPLETE` aggiunge un dettaglio `BELOW_REQUIRED` per ogni strumento con meno disponibili del richiesto: «Clarinetto: 2 disponibili su 4.» Il controllo segue già la regola della scadenza: avviso prima, bloccante dopo.
- Il minimo totale si somma all'organico. Il piano di preparazione continua a richiederlo quando la disponibilità è richiesta, come prima: con l'organico può valere 1.
- L'archivista, che legge la valutazione ma non le persone, riceve un solo dettaglio senza strumenti né conteggi.
- Con organico richiesto, il controllo euristico `INSTRUMENT_NOT_COVERED` non si calcola, perché l'organico lo sostituisce.
- Dopo l'evento, il riepilogo della preparazione confronta l'organico con le presenze per strumento di convocazione.

### Serie

- Il modello della serie ha modalità, criteri e organico. `applyOccurrenceTemplate` li copia sulle occorrenze generate e ne risolve i convocati.
- Una modifica della serie da un'occorrenza in poi, o sulle occorrenze future, aggiorna criteri e organico delle occorrenze nel perimetro e ne ricalcola i convocati. Le eccezioni non cambiano, come per gli altri campi.
- Una modifica dei criteri su una sola occorrenza la rende un'eccezione, come le altre modifiche.
- La risoluzione per molte occorrenze avviene in una sola transazione, con una query per i soci e inserimenti per insiemi. Il limite di 500 occorrenze resta invariato.

### Statistiche delle presenze

Per gli eventi con convocazione selettiva, gli attesi sono i convocati. Le [statistiche](attendance-statistics-spec.md) aggiungono il raggruppamento per strumento di convocazione, che per questi eventi sostituisce il primo strumento del socio.

### Compensi, feed e copia della preparazione

- I compensi restano legati alle presenze: un non convocato presente riceve la sua quota.
- Il feed resta invariato. L'evento compare nel feed di chi lo vede, convocato o no.
- La [copia della preparazione](event-preparation-reuse-spec.md) non copia convocati né organico: sono dati dell'evento, non del piano. Copiarli è una decisione rinviata.

## API

| Metodo | Percorso | Uso |
| --- | --- | --- |
| `GET` | `/api/calendar-events/{id}/convocation` | modalità, criteri, convocati con strumento, risposta e presenza, disponibili non convocati, organico e copertura, scarto rispetto ai criteri |
| `PUT` | `/api/calendar-events/{id}/convocation` | modalità, criteri e organico, con `version`; ricalcola i convocati |
| `POST` | `/api/calendar-events/{id}/convocation/refresh` | **Aggiorna convocati** dai criteri correnti |
| `POST` | `/api/calendar-events/{id}/convocation/invitees` | convoca una persona, aggiungendo un criterio `USER` |
| `PATCH` | `/api/calendar-events/{id}/convocation/invitees/{userId}` | cambia lo strumento di convocazione |
| `POST` | `/api/calendar-events/convocation/preview` | risolve criteri non salvati, per il dialogo |
| `GET` | `/api/calendar-event-series/{id}/convocation` | modalità, criteri, organico e versione del modello della serie |
| `PUT` | `/api/calendar-event-series/{id}/convocation` | modalità, criteri e organico della serie, con `sourceOccurrenceId` facoltativo |

Le API di gestione richiedono `TENANT_MANAGERS` e `@RequiresTenantFeature(EVENT_CONVOCATIONS)`. `POST /api/calendar-events` e la creazione di una serie accettano una `convocation` facoltativa, con lo stesso corpo senza `version`, così evento e convocazione nascono nella stessa transazione.

Nel `PUT`, `rules` o `staffing` assenti conservano i valori salvati; un elenco vuoto li svuota.

Le ricerche del calendario per utenti ed esterni accettano `convokedOnly=true` e restituiscono `convoked`, `expectedToRespond` e lo strumento di convocazione, senza elenchi di altre persone.

Corpo di `PUT /api/calendar-events/{id}/convocation`:

```json
{
  "version": 7,
  "mode": "SELECTED",
  "rules": [
    { "type": "INSTRUMENT", "instrumentId": 4 },
    { "type": "INSTRUMENT", "instrumentId": 9 },
    { "type": "USER", "userId": 112 },
    { "type": "EXCLUDED_USER", "userId": 87 }
  ],
  "staffing": [
    { "instrumentId": 4, "requiredCount": 4 },
    { "instrumentId": 9, "requiredCount": 2 }
  ]
}
```

### Errori

| Stato | Chiave | Caso |
| --- | --- | --- |
| `400` | `calendar.convocation.invalid` | modalità sconosciuta, criterio incompleto o duplicato, selettiva senza criteri |
| `400` | `calendar.convocation.limit` | oltre 200 criteri |
| `400` | `calendar.staffing.invalid` | strumento duplicato o quantità fuori intervallo |
| `400` | `calendar.staffing.limit` | oltre 100 righe |
| `403` | `tenantFeature.eventConvocations.disabled` | funzionalità spenta |
| `404` | `calendar.convocation.referenceNotFound` | strumento o persona di un altro tenant o inesistente |
| `409` | `calendar.convocation.versionConflict` | evento modificato nel frattempo |
| `422` | `calendar.convocation.audienceInvalid` | persona che non vedrebbe l'evento, per esempio un esterno su un evento `COMPLETE` |
| `422` | `calendar.convocation.notInvited` | cambio di strumento per chi non è convocato |

## Interfaccia

### Dettaglio dell'evento, per i gestori

Riquadro **Convocazione**:

- interruttore **Tutta l'associazione** / **Convocazione selettiva**;
- selezione degli strumenti, con scorciatoie per famiglia strumentale (legni, sassofoni, ottoni…), e delle persone, con ricerca;
- elenco delle esclusioni, con le persone scelte tra quelle del tenant;
- anteprima del numero di convocati prima del salvataggio;
- elenco dei convocati con strumento, risposta e presenza, e la sezione **Disponibili non convocati**;
- indicazione dei soci che corrispondono ai criteri senza essere convocati, con **Aggiorna convocati**.

Riquadro **Organico richiesto**:

- righe strumento e quantità;
- copertura per strumento: disponibili, non disponibili, senza risposta, richiesti; dopo l'evento anche i presenti;
- stato sintetico: «Organico completo» oppure «Mancano 2 trombe».

Il registro delle presenze propone per primi i convocati e segna «Non convocato» chi viene aggiunto da fuori.

Convocazione e organico si salvano insieme, separatamente dai dati dell'evento: il riquadro è una delle unità indipendenti della pagina, con la propria guardia di uscita e il proprio dialogo in caso di conflitto.

### Calendario, per i soci

- L'evento mostra «Convocato · Clarinetto» oppure «Non convocato».
- Il filtro **Solo le mie convocazioni** usa `convokedOnly`.
- La richiesta di disponibilità e la voce della dashboard compaiono solo a chi è atteso. Un non convocato può comunque rispondere dal dettaglio.

### Serie

Il dialogo di creazione ha gli stessi riquadri, per un evento singolo e per una serie, con l'anteprima del numero di convocati. Nel dettaglio di un'occorrenza vale la scelta già esistente fra «solo questa», «da questa in poi» e «occorrenze future».

## Osservabilità

- `taurus.event_convocations.resolutions`, con `.occurrences`, `.invitees` e `.duration`, per ambito `EVENT` o `SERIES`;
- `taurus.event_convocations.notifications` per tipo, `INVITED` o `CANCELLED`, una per destinatario;
- log con identificativi di evento e serie e conteggi, mai nomi.

## Prestazioni

- La risoluzione per un evento usa un numero fisso di query, indipendente dai criteri.
- Una serie di 500 occorrenze con 200 convocati ciascuna si risolve entro 10 secondi in staging, con inserimenti per insiemi. `CalendarEventSeriesConvocationIT` la misura in 5,5 secondi su PostgreSQL in Testcontainers; la misura in staging resta da fare.
- Le voci delle risposte contano i convocati nelle query che esistono già. La voce dell'organico aggiunge una query aggregata e porta la misura della dashboard da 14 a 15 query con la preparazione spenta, 16 con la voce delle [quote associative](membership-fees-spec.md#dashboard-operativa). Il limite sale da 15 a 16, con la nuova misura documentata nella [specifica della dashboard](operational-dashboard-spec.md#prestazioni): la richiesta completa di un amministratore senza `ROLE_USER` ne usa 15, perché la sua voce personale non si interroga più.
- La valutazione della preparazione resta a 8 query: convocati e organico si leggono insieme alle risposte.

## Strategia di test

### Backend

- `ConvocationResolverTest`:
  - strumenti, persone ed esclusioni;
  - ruoli per stato dell'evento;
  - più strumenti e primo strumento corrispondente;
  - strumento scelto a mano conservato al ricalcolo;
  - passaggio fra `SELECTED` e `ALL`.
- `EventAudienceResolverTest`: attesi per convocazione generale, come oggi nel conteggio dei gestori, nella preparazione e nel calendario, e per convocazione selettiva.
- `ConvocationIT`:
  - autorizzazioni per ruolo, archivista compreso;
  - funzionalità spenta, con eventi che tornano generali;
  - isolamento tra tenant;
  - riferimenti estranei;
  - conflitto di versione;
  - esterni su eventi `COMPLETE` rifiutati anche alla pubblicazione;
  - notifiche ai soli convocati, senza doppioni nelle riprese;
  - promemoria cancellato a chi viene tolto;
  - risposta dei non convocati conservata e separata;
  - elenchi di altre persone assenti dalle risposte per utenti ed esterni.
- `CalendarEventSeriesConvocationIT`: copia nelle occorrenze, propagazione da un'occorrenza in poi, eccezioni intatte, 500 occorrenze entro i tempi.
- `CalendarOperationProviderTest` ed `EventPreparationServiceTest`, che contiene le prove della valutazione:
  - attesi dai convocati;
  - voce personale assente per gestori e archivista senza `ROLE_USER`;
  - nuova voce dell'organico con deduplicazione;
  - dettaglio `BELOW_REQUIRED`;
  - euristica degli strumenti spenta con organico.
- `PayoutServiceTest`: quote invariate per i presenti non convocati.
- `EventPreparationIT`: al più 16 query della dashboard con la preparazione spenta, con convocazioni e organico.

### Frontend

Specifiche dei riquadri di convocazione e organico, dell'anteprima, del calendario personale con filtro ed etichette, del registro presenze con i convocati per primi.

### End to end

Un gestore crea una prova di sezione per due strumenti. Un socio convocato riceve la notifica e risponde. Un socio non convocato vede l'evento segnato «Non convocato». La dashboard conta soltanto le risposte mancanti dei convocati. `e2e/specs/event-convocations.spec.ts` esegue lo scenario e controlla i riquadri con axe e a 320 pixel (vedi [README della suite](../taurus-fe/e2e/README.md)).

## Criteri di accettazione

1. Eventi e serie esistenti, e quelli con convocazione generale, si comportano come oggi. L'unica differenza è la voce personale della dashboard, che non compare più a chi gestisce il tenant senza `ROLE_USER`.
2. Con convocazione selettiva, i convocati sono un elenco nominale salvato, con strumento di convocazione.
3. Nessun convocato cambia senza un'azione del gestore.
4. Dashboard, preparazione e statistiche usano la stessa regola degli attesi.
5. Le notifiche di convocazione arrivano solo alle persone aggiunte o tolte, una volta per operazione.
6. L'organico richiesto produce una copertura per strumento nel dettaglio, nella preparazione e nella dashboard.
7. Le modifiche della serie aggiornano le occorrenze secondo le regole di propagazione esistenti.
8. Utenti ed esterni sanno se sono convocati, ma non ricevono l'elenco degli altri.
9. I compensi non cambiano.
10. Con la funzionalità spenta, tutti gli eventi tornano alla convocazione generale senza perdere dati.
11. La dashboard resta entro 16 query con la preparazione spenta, voce delle quote associative compresa.

## Adozione

Il lavoro si rilascia in tre passi, ciascuno verificabile da solo:

1. `EventAudienceResolver` al posto delle tre regole attuali. L'unico effetto visibile è la voce personale della dashboard, che non compare più a chi gestisce il tenant senza `ROLE_USER`. È condiviso con le statistiche delle presenze.
2. Convocazioni per evento e serie, notifiche, dashboard e calendario personale.
3. Organico richiesto, copertura, preparazione e nuova voce della dashboard.

Altri punti:

- Le migrazioni aggiungono colonne con valore `ALL`, tabelle nuove e un valore del pubblico delle notifiche.
- La specifica della preparazione e quella della dashboard descrivono la regola unica dal 2026-11-23.
- Rollback: la versione precedente ignora colonne e tabelle e tratta tutti gli eventi come generali. Il valore `EVENT_INVITEES` va consegnato o rimosso dall'outbox prima del rollback, perché la versione precedente non sa risolverlo.

## Piano di sviluppo

Lo sviluppo procede in sei fasi, che seguono i tre passi dell'[adozione](#adozione):

- il primo passo è la fase 1;
- il secondo passo comprende le fasi da 2 a 5;
- il terzo passo è la fase 6.

Ogni fase si chiude su un ramo verificato e unibile da solo. Con `EVENT_CONVOCATIONS` spenta, che è il valore predefinito, tutti gli eventi restano a convocazione generale e le API di gestione rispondono `403`. Il comando che accende la funzionalità compare nel dettaglio del tenant solo con la fase 5: prima di allora le convocazioni esistono nel codice, ma nessun tenant le usa.

Le sei fasi sono concluse. I tre passi dell'adozione non sono stati rilasciati separatamente: la funzionalità arriva intera, con il comando nel dettaglio del tenant già presente e il flag spento.

| Fase | Contenuto | Moduli | Dipende da | Dimensione |
| ---: | --- | --- | --- | --- |
| 1 | Regola unica degli attesi | BE, FE | — | media |
| 2 | Funzionalità, modello e convocazioni dell'evento | BE | 1 | alta |
| 3 | Notifiche e promemoria | BE | 2 | media |
| 4 | Convocazioni delle serie | BE | 2, 3 | media |
| 5 | Interfaccia delle convocazioni | FE | 3, 4 | media |
| 6 | Organico richiesto, preparazione, dashboard e chiusura | BE, FE, documentazione | 5 | media |

La fase 1 serve anche alle [statistiche delle presenze](attendance-statistics-spec.md#piano-di-sviluppo), che riusano il componente e vi aggiungono la lettura degli attesi alla data dell'evento.

### Fase 1: regola unica degli attesi

- `EventAudienceResolver` sostituisce le tre copie della regola:
  - `CalendarOperationProvider`, nelle due voci delle risposte;
  - `PreparationSnapshot.Participants.expected()`, alimentato da `EventPreparationLoader`;
  - `matchesAttention` in `calendar-events.component.ts`.
- La voce personale `CALENDAR_AVAILABILITY_REQUIRED` usa la stessa regola: non la vedono più Super Admin, Admin, Direttivo e archivista senza `ROLE_USER`, come stabiliscono le [decisioni](#decisioni).
- Il componente legge gli utenti attivi con una sola query per richiesta, come oggi, quindi non cambia il numero di query di dashboard e preparazione. La lettura alla data dell'evento, con le date di appartenenza al tenant, la aggiungono le statistiche delle presenze.
- Il DTO dell'evento espone per chi chiama `expectedToRespond`, calcolato in `CalendarEventsServiceImpl.visibleTo`, che già adatta l'evento a chi lo legge. Il filtro `my-missing-availability` del calendario lo usa.
- Il filtro `missing-availability` dei gestori oggi rifà il conto nel browser, sui ruoli di tutti gli utenti. Passa a `GET /api/dashboard/operations/calendar-events?attention=missing-availability`, come già fanno i filtri della preparazione. Così l'elenco coincide con il conteggio della dashboard.
- Test:
  - `EventAudienceResolverTest` con la stessa risposta del conteggio dei gestori, della preparazione e del calendario;
  - `CalendarOperationProviderTest` aggiornato per la voce personale, che non compare più a gestori e archivista senza `ROLE_USER`;
  - `EventPreparationEvaluatorTest` ed `EventPreparationIT` invariati;
  - spec del calendario.

### Fase 2: funzionalità, modello e convocazioni dell'evento

- `TenantFeature.EVENT_CONVOCATIONS`, con la dipendenza da `CALENDAR` accanto a quelle esistenti, e la colonna pubblica `tenant.event_convocations_enabled` mappata come le altre funzionalità.
- Migrazione tenant unica con modalità, criteri, convocati e organico di eventi e serie. Le tabelle dell'organico restano inutilizzate fino alla fase 6, senza una seconda migrazione.
- `ConvocationResolver`:
  - risolve i criteri con un numero fisso di query: utenti con strumenti e ruoli, criteri, convocati attuali;
  - applica le regole della [risoluzione](#risoluzione-dei-convocati), strumento di convocazione compreso;
  - conserva lo strumento scelto a mano.
- `ConvocationService` e le API dell'evento: lettura, salvataggio con `version`, **Aggiorna convocati**, convocazione di una persona, cambio di strumento e anteprima. Tutte con `@RequiresTenantFeature(EVENT_CONVOCATIONS)` e riservate a `TENANT_MANAGERS`.
- Al passaggio da `DRAFT` a `COMPLETE` o `PUBLIC`, `CalendarEventsServiceImpl.update` rifiuta i criteri incompatibili con `calendar.convocation.audienceInvalid`.
- `EventAudienceResolver` restituisce i convocati per gli eventi `SELECTED` quando la funzionalità è attiva. Nella dashboard le query di riepilogo delle risposte che esistono già contano i convocati, senza query in più.
- `visibleTo` aggiunge `convoked` e lo strumento di convocazione. `convokedOnly` entra in `CalendarEventsCriteria`, che le ricerche già traducono in una `Specification` JPA.
- La risposta dei non convocati resta quella di oggi: `setAvailability` non cambia. La lettura della convocazione separa i «Disponibili non convocati».
- Codici d'errore nel [catalogo](application-errors-standard.md) e messaggi del frontend nello stesso commit, perché `check-error-catalog.mjs` rifiuta un codice del backend senza messaggio.
- Test: `ConvocationResolverTest`, `EventAudienceResolverTest` per la convocazione selettiva e `ConvocationIT` per autorizzazioni, isolamento, riferimenti estranei, conflitti, esterni e assenza degli elenchi altrui.

### Fase 3: notifiche e promemoria

- `NotificationAudienceType.EVENT_INVITEES`, con l'aggiornamento del vincolo `ck_notification_audience_type` come nella migrazione che ha introdotto `EXCLUDED_USER`. `NotificationRecipientResolver` risolve i convocati attivi alla consegna.
- In `NoticesAspect`, i rami di creazione e modifica degli eventi scelgono oggi il pubblico in base allo stato. Per un evento `SELECTED` con la funzionalità attiva usano invece i convocati e i gestori. Per le modifiche aggiungono chi ha risposto `AVAILABLE`.
- `ConvocationService` invia «convocazione» e «convocazione annullata» con `NotificationPublisher` e la chiave deterministica (`NotificationEventKey.deterministic`). `NotificationFeaturePolicy` lega queste notifiche a `EVENT_CONVOCATIONS`.
- Chi viene tolto dai convocati perde i promemoria Web Push in attesa, con `PushReminderRepository.deleteAllByEventIdAndUserIdAndStatus`, che esiste già.
- Metrica `taurus.event_convocations.notifications`.
- Test: notifiche ai soli convocati, nessun doppione nelle riprese, promemoria cancellato.

### Fase 4: convocazioni delle serie

- Modalità, criteri e organico sul modello della serie. `CalendarEventSeriesServiceImpl.applyOccurrenceTemplate` li copia sulle occorrenze in tutti i percorsi che già lo chiamano: generazione, modifica da un'occorrenza in poi, ripristino.
- Risoluzione di più occorrenze in una sola transazione, con una query per i soci e inserimenti a blocchi. Le eccezioni restano intatte e una modifica su una sola occorrenza la rende un'eccezione.
- Una sola notifica per persona per ogni operazione sulla serie.
- API `PUT /api/calendar-event-series/{id}/convocation` e metrica `taurus.event_convocations.resolutions`.
- Test: `CalendarEventSeriesConvocationIT`, compresa la misura con 500 occorrenze.

### Fase 5: interfaccia delle convocazioni

- Comando della funzionalità nel dettaglio del tenant e in `tenant-feature.service.ts`: da qui la funzionalità si può accendere.
- Nel dettaglio dell'evento, il riquadro **Convocazione** con anteprima, convocati, **Disponibili non convocati**, **Convoca** e **Aggiorna convocati**. Gli stessi riquadri compaiono nel dialogo della serie.
- Nel calendario, le etichette «Convocato · Clarinetto» e «Non convocato» e il filtro **Solo le mie convocazioni**.
- Il registro delle presenze propone per primi i convocati.
- Passo della guida con `requires: [EVENT_CONVOCATIONS]` e nuova revisione del catalogo della guida. Per i componenti PrimeNG si consulta `docs/llms-full.md`.
- Aggiornamento della [preparazione](event-preparation-spec.md) e della [dashboard operativa](operational-dashboard-spec.md), come chiede l'adozione.
- Test: spec dei riquadri e del calendario e scenario end to end.

### Fase 6: organico richiesto, preparazione, dashboard e chiusura

- Organico nel corpo di `PUT .../convocation` di evento e serie. La lettura riporta la copertura per strumento: disponibili, non disponibili, senza risposta, richiesti e, dopo l'evento, presenti.
- Preparazione:
  - `EventPreparationLoader` legge organico e convocati di tutti gli eventi candidati insieme;
  - `EventPreparationEvaluator` aggiunge il dettaglio `BELOW_REQUIRED` ad `AVAILABILITY_INCOMPLETE`;
  - con l'organico non calcola più `INSTRUMENT_NOT_COVERED`;
  - dopo l'evento confronta l'organico con le presenze.
- Voce `CALENDAR_STAFFING_INCOMPLETE` in `CalendarOperationProvider`, con la deduplicazione rispetto alla preparazione. È l'unica query nuova della dashboard: il limite sale da 15 a 16 in `EventPreparationIT` e nella [specifica della dashboard](operational-dashboard-spec.md#prestazioni), con la nuova misura. Il percorso `/calendar?attention=staffing-incomplete` va in `TARGET_PATHS`, l'attenzione `staffing-incomplete` nell'endpoint degli identificativi e il percorso ammesso nel widget.
- Riquadro **Organico richiesto** nel dettaglio dell'evento e nel dialogo della serie.
- Catalogo: stato `implemented`, prove e soglie di copertura aggiornate. Voce nel [runbook dei test](runbook-test.md).
- Verifiche: `./mvnw verify -Dtaurus.test.requireDocker=true`, `npm run test:coverage`, `npm run build`, la suite end to end e i validatori del catalogo.

### Punti di attenzione

- **Bilancio della preparazione.** `EventPreparationIT` fissa al più 8 query per valutare qualunque numero di eventi. Il limite regge: convocati, organico e risposte arrivano con una sola query.
- **Notifiche degli eventi `COMPLETE`.** Oggi la creazione di un evento `COMPLETE` avvisa soltanto amministratori, Direttivo e archivista; solo gli eventi `PUBLIC` avvisano tutto il tenant. Con la convocazione selettiva anche i convocati di un evento `COMPLETE` ricevono la notifica. È voluto, perché la convocazione è un invito; lo verificano `NoticesAspectTest` e `ConvocationIT`.

### Scelte dello sviluppo

| Punto | Bozza | Realizzato |
| --- | --- | --- |
| Versione della convocazione | `version` dell'evento | Colonna `convocation_version` propria: le risposte dei soci non fanno fallire il salvataggio del gestore |
| Chiave delle notifiche | una per persona | Una riga dell'outbox per testo, con i destinatari nella chiave |
| Serie | solo `PUT` | Anche `GET`, per aprire il modello della serie senza passare da un'occorrenza |
| Creazione | non descritta | Accettata nel corpo della creazione, nella stessa transazione |
| Minimo totale della preparazione | facoltativo | Resta obbligatorio quando la disponibilità è richiesta: toglierlo cambierebbe i piani di chi non usa l'organico |
| Dettaglio `BELOW_REQUIRED` | uguale per tutti | L'archivista non riceve strumenti né conteggi, come stabilisce la tabella delle [autorizzazioni](#autorizzazioni-e-tenant) |
| Cancellazione GDPR | non descritta | Convocati, righe eliminate comprese, e criteri che nominano la persona vengono cancellati; risposte e presenze restano anonime con il profilo |

Un effetto esce dal perimetro delle convocazioni. Le opzioni non scelte di `p-selectbutton` e `p-togglebutton` avevano un contrasto di 4,34:1 nel tema Aura in modalità chiara: `accessible-theme.ts` ne scurisce il testo in tutta l'applicazione (vedi lo [standard di layout](taurus-layout-standard.md)).

## Decisioni rinviate

- Eventi riservati ai convocati, con visibilità diversa dallo stato.
- Feed personale filtrato per convocazione, insieme al feed dei soli eventi per cui si è disponibili.
- Parti numerate (1°, 2°) e assegnazione delle parti alle persone.
- Conferma della convocazione distinta dalla disponibilità, con scadenza.
- Copia di criteri e organico con la copia della preparazione e nei modelli.
- Raggruppamento delle statistiche per strumento di convocazione: arriva con le [statistiche delle presenze](attendance-statistics-spec.md), che non sono ancora sviluppate.
- Ripartizione dei compensi limitata ai convocati, come opzione.

## Requisiti aperti

Nessuno: le decisioni sono raccolte nella sezione [Decisioni](#decisioni).

## Osservazioni sul codice esistente

La ricerca per questa specifica ha trovato tre comportamenti indipendenti dalle convocazioni, confermati il 2026-11-20 leggendo il codice e corretti lo stesso giorno:

- `/api/user/calendar-events` e `/api/external/calendar-events` restituivano gli elenchi di disponibili, non disponibili e presenti con identificativo, nome, cognome, data di risposta, orario d'arrivo e nota della presenza, e il dettaglio dell'evento li mostrava, note comprese, a utenti ed esterni. Decisione del 2026-11-20: chi non gestisce il tenant, cioè utenti e archivista, riceve nome, cognome, data di risposta e orario d'arrivo degli altri partecipanti, senza identificativi, note, compenso e costi; gli esterni ricevono soltanto la propria risposta e la propria presenza. La propria voce conserva l'identificativo, che il client usa per riconoscere la propria risposta. Il servizio di gestione del calendario applica questa vista a ogni chiamante che non è gestore, e le facciate di utenti ed esterni restringono poi stati e partecipanti. La [specifica della preparazione](event-preparation-spec.md) è allineata;
- gli stessi endpoint accettavano il filtro `presentUserId` per qualunque utente, quindi un socio poteva elencare gli eventi a cui un altro socio era presente. Ora il filtro vale sempre per chi chiama, e senza un utente nel tenant non restituisce eventi;
- `GET /api/users/me/calendar-events`, aperto a ogni utente autenticato, chiamava il servizio di gestione senza la mascheratura del servizio utente: la risposta conteneva compenso e costi, e un utente esterno riceveva anche gli eventi `COMPLETE` a cui era presente. Corretto il 2026-11-20: l'endpoint passa dal servizio dei soci o da quello degli esterni, secondo i ruoli, e `OwnCalendarEventsIT` lo verifica su PostgreSQL, elenchi dei partecipanti compresi.

L'archivista legge il calendario dall'endpoint di gestione, che gli mostra anche le bozze necessarie a preparare il programma: dal 2026-11-20 ne riceve la vista di chi non gestisce il tenant, senza identificativi altrui, note, compenso e costi, e il filtro `presentUserId` vale anche per lui solo per sé.
