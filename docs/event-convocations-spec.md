# Convocazioni nominali e organico per parte

Per ogni evento o serie si indica chi è convocato: tutta l'associazione, alcune sezioni strumentali o singole persone. Si può anche fissare l'organico richiesto per strumento, per esempio 4 clarinetti e 2 trombe. Richieste di disponibilità, notifiche, promemoria, dashboard, preparazione e statistiche considerano i convocati.

## Stato del documento

ID catalogo: `event-convocations`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

Oggi ogni evento si rivolge a tutta l'associazione. Chi deve rispondere si deduce dai ruoli: `ROLE_USER` per gli eventi `COMPLETE`, più `ROLE_USER_EXTERNAL` per quelli `PUBLIC`.

Una banda però lavora spesso per sottoinsiemi: prove di sezione, servizi con organico ridotto, piccoli gruppi. Per questi eventi oggi:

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

## Autorizzazioni e tenant

| Operazione | Super Admin | Admin | Direttivo | Archivista | Tesoriere | Utente | Utente esterno |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Modificare criteri, convocati e organico | sì | sì | sì | no | no | no | no |
| Vedere convocati e copertura dell'organico | sì | sì | sì | no | no | no | no |
| Sapere se si è convocati e per quale strumento | sì | sì | sì | sì | sì | sì | sì |

L'archivista modifica gli eventi ma non le persone coinvolte. È la stessa separazione che gli toglie il registro delle presenze.

Gli utenti non ricevono l'elenco degli altri convocati. Ogni query lavora nello schema del tenant attivo e verifica che strumenti e persone appartengano al tenant.

## Modello dati

Migrazione tenant `yyyyMMddHHmmss_event_convocations.xml`, inclusa in `tenant-master.xml`. Migrazione pubblica con la colonna `public.tenant.event_convocations_enabled`, predefinita `false`.

### Modalità

`calendar_event` e `calendar_event_series` ricevono `convocation_mode VARCHAR(16) NOT NULL DEFAULT 'ALL'`, con valori `ALL` e `SELECTED`. Gli eventi e le serie esistenti restano `ALL`.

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

Un criterio `USER` su un utente che non vedrebbe l'evento è un errore (`422 calendar.convocation.audienceInvalid`), non un'esclusione silenziosa. Per gli eventi in `DRAFT` la verifica si fa alla pubblicazione: il passaggio a `COMPLETE` o `PUBLIC` rifiuta i criteri incompatibili con la stessa chiave.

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

- convocazione `ALL`: la regola attuale;
- convocazione `SELECTED`: i convocati.

Il frontend del calendario smette di ripetere la regola. Il DTO dell'evento espone per l'utente corrente `expectedToRespond`, `convoked` e lo strumento di convocazione.

### Disponibilità

- La risposta resta quella attuale, per sé, `AVAILABLE` o `UNAVAILABLE`.
- Un non convocato può rispondere. La risposta non entra negli attesi né nell'organico e il gestore la vede tra i «Disponibili non convocati», con il comando **Convoca**.
- Togliere una persona dai convocati non cancella la sua risposta, che resta un suo dato. Il promemoria Web Push di quella persona viene cancellato, perché non è più attesa.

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

La chiave di deduplicazione è `convocation:{eventId}:{userId}:{invitedAt}`, per evitare doppioni nelle riprese della consegna.

### Dashboard operativa

- `CALENDAR_RESPONSES_MISSING` e `CALENDAR_AVAILABILITY_REQUIRED` usano gli attesi di `EventAudienceResolver`. La voce personale compare solo agli attesi.
- Nuova voce `CALENDAR_STAFFING_INCOMPLETE` per `TENANT_MANAGERS`: eventi nella finestra di `calendar-look-ahead-days` con organico richiesto non coperto dai disponibili. Il percorso è `/calendar-events?attention=staffing-incomplete`.
  - Severità `WARNING`, `DANGER` nelle ultime 24 ore, come le risposte mancanti.
  - Gli eventi già contati dalla preparazione con `AVAILABILITY_INCOMPLETE` non si ripetono, con la stessa deduplicazione delle risposte mancanti.

### Preparazione

- I partecipanti attesi sono quelli di `EventAudienceResolver`.
- Con organico richiesto, il controllo `AVAILABILITY_INCOMPLETE` aggiunge un dettaglio `BELOW_REQUIRED` per ogni strumento con meno disponibili del richiesto: «Clarinetto: 2 disponibili su 4.» Il controllo segue già la regola della scadenza: avviso prima, bloccante dopo.
- Il minimo totale resta facoltativo e si somma all'organico.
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
| `PUT` | `/api/calendar-event-series/{id}/convocation` | modalità, criteri e organico della serie, con `sourceOccurrenceId` facoltativo |

Le API di gestione richiedono `TENANT_MANAGERS` e `@RequiresTenantFeature(EVENT_CONVOCATIONS)`.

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
- elenco delle esclusioni;
- anteprima del numero di convocati prima del salvataggio;
- elenco dei convocati con strumento, risposta e presenza, e la sezione **Disponibili non convocati**;
- indicazione dei soci che corrispondono ai criteri senza essere convocati, con **Aggiorna convocati**.

Riquadro **Organico richiesto**:

- righe strumento e quantità;
- copertura per strumento: disponibili, non disponibili, senza risposta, richiesti; dopo l'evento anche i presenti;
- stato sintetico: «Organico completo» oppure «Mancano 2 trombe».

Il registro delle presenze propone per primi i convocati e segna «Non convocato» chi viene aggiunto da fuori.

### Calendario, per i soci

- L'evento mostra «Convocato · Clarinetto» oppure «Non convocato».
- Il filtro **Solo le mie convocazioni** usa `convokedOnly`.
- La richiesta di disponibilità e la voce della dashboard compaiono solo a chi è atteso. Un non convocato può comunque rispondere dal dettaglio.

### Serie

Il dialogo della serie ha gli stessi riquadri. Per le modifiche vale la scelta già esistente fra «solo questa», «da questa in poi» e «occorrenze future».

## Osservabilità

- `taurus.event_convocations.resolutions` con numero di occorrenze e convocati, e durata;
- `taurus.event_convocations.notifications` per tipo;
- log con identificativi di evento e serie e conteggi, mai nomi.

## Prestazioni

- La risoluzione per un evento usa un numero fisso di query, indipendente dai criteri.
- Una serie di 500 occorrenze con 200 convocati ciascuna si risolve entro 10 secondi in staging, con inserimenti per insiemi.
- Le voci della dashboard aggiungono al più due query aggregate, da sommare al bilancio della dashboard.

## Strategia di test

### Backend

- `ConvocationResolverTest`:
  - strumenti, persone ed esclusioni;
  - ruoli per stato dell'evento;
  - più strumenti e primo strumento corrispondente;
  - strumento scelto a mano conservato al ricalcolo;
  - passaggio fra `SELECTED` e `ALL`.
- `EventAudienceResolverTest`: attesi per convocazione generale, invariati rispetto a oggi, e per convocazione selettiva.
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
- `CalendarOperationProviderTest` ed `EventPreparationEvaluatorTest`:
  - attesi dai convocati;
  - nuova voce dell'organico con deduplicazione;
  - dettaglio `BELOW_REQUIRED`;
  - euristica degli strumenti spenta con organico.
- `PayoutServiceTest`: quote invariate per i presenti non convocati.

### Frontend

Spec dei riquadri di convocazione e organico, dell'anteprima, del calendario personale con filtro ed etichette, del registro presenze con i convocati per primi.

### End to end

Un gestore crea una prova di sezione per due strumenti. Un socio convocato riceve la notifica e risponde. Un socio non convocato vede l'evento segnato «Non convocato». La dashboard conta soltanto le risposte mancanti dei convocati.

## Criteri di accettazione

1. Eventi e serie esistenti, e quelli con convocazione generale, si comportano esattamente come oggi.
2. Con convocazione selettiva, i convocati sono un elenco nominale salvato, con strumento di convocazione.
3. Nessun convocato cambia senza un'azione del gestore.
4. Dashboard, preparazione e statistiche usano la stessa regola degli attesi.
5. Le notifiche di convocazione arrivano solo alle persone aggiunte o tolte, una volta per operazione.
6. L'organico richiesto produce una copertura per strumento nel dettaglio, nella preparazione e nella dashboard.
7. Le modifiche della serie aggiornano le occorrenze secondo le regole di propagazione esistenti.
8. Utenti ed esterni sanno se sono convocati, ma non ricevono l'elenco degli altri.
9. I compensi non cambiano.
10. Con la funzionalità spenta, tutti gli eventi tornano alla convocazione generale senza perdere dati.

## Adozione

Il lavoro si rilascia in tre passi, ciascuno verificabile da solo:

1. `EventAudienceResolver` al posto delle tre regole attuali, senza effetti visibili. È condiviso con le statistiche delle presenze.
2. Convocazioni per evento e serie, notifiche, dashboard e calendario personale.
3. Organico richiesto, copertura, preparazione e nuova voce della dashboard.

Altri punti:

- Le migrazioni aggiungono colonne con valore `ALL`, tabelle nuove e un valore del pubblico delle notifiche.
- La specifica della preparazione e quella della dashboard vanno aggiornate quando il secondo passo è rilasciato: l'euristica non è più l'unica regola.
- Rollback: la versione precedente ignora colonne e tabelle e tratta tutti gli eventi come generali. Il valore `EVENT_INVITEES` va consegnato o rimosso dall'outbox prima del rollback, perché la versione precedente non sa risolverlo.

## Decisioni rinviate

- Eventi riservati ai convocati, con visibilità diversa dallo stato.
- Feed personale filtrato per convocazione, insieme al feed dei soli eventi per cui si è disponibili.
- Parti numerate (1°, 2°) e assegnazione delle parti alle persone.
- Conferma della convocazione distinta dalla disponibilità, con scadenza.
- Copia di criteri e organico con la copia della preparazione e nei modelli.
- Ripartizione dei compensi limitata ai convocati, come opzione.

## Requisiti aperti

- Confermare che i non convocati possano dichiarare la disponibilità.
- Confermare che i nuovi soci non vengano convocati automaticamente agli eventi futuri.
- Confermare che il Direttivo gestisca le convocazioni.

## Osservazioni sul codice esistente

La ricerca per questa specifica ha trovato tre comportamenti indipendenti dalle convocazioni, confermati il 2026-11-20 leggendo il codice e corretti lo stesso giorno:

- `/api/user/calendar-events` e `/api/external/calendar-events` restituivano gli elenchi di disponibili, non disponibili e presenti con identificativo, nome, cognome, data di risposta, orario d'arrivo e nota della presenza, e il dettaglio dell'evento li mostrava, note comprese, a utenti ed esterni. Decisione del 2026-11-20: chi non gestisce il tenant, cioè utenti e archivista, riceve nome, cognome, data di risposta e orario d'arrivo degli altri partecipanti, senza identificativi, note, compenso e costi; gli esterni ricevono soltanto la propria risposta e la propria presenza. La propria voce conserva l'identificativo, che il client usa per riconoscere la propria risposta. Il servizio di gestione del calendario applica questa vista a ogni chiamante che non è gestore, e le facciate di utenti ed esterni restringono poi stati e partecipanti. La [specifica della preparazione](event-preparation-spec.md) è allineata;
- gli stessi endpoint accettavano il filtro `presentUserId` per qualunque utente, quindi un socio poteva elencare gli eventi a cui un altro socio era presente. Ora il filtro vale sempre per chi chiama, e senza un utente nel tenant non restituisce eventi;
- `GET /api/users/me/calendar-events`, aperto a ogni utente autenticato, chiamava il servizio di gestione senza la mascheratura del servizio utente: la risposta conteneva compenso e costi, e un utente esterno riceveva anche gli eventi `COMPLETE` a cui era presente. Corretto il 2026-11-20: l'endpoint passa dal servizio dei soci o da quello degli esterni, secondo i ruoli, e `OwnCalendarEventsIT` lo verifica su PostgreSQL, elenchi dei partecipanti compresi.

L'archivista legge il calendario dall'endpoint di gestione, che gli mostra anche le bozze necessarie a preparare il programma: dal 2026-11-20 ne riceve la vista di chi non gestisce il tenant, senza identificativi altrui, note, compenso e costi, e il filtro `presentUserId` vale anche per lui solo per sé.
