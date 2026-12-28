# Statistiche delle presenze

Una pagina per amministratori e direttivo che mostra, per un periodo, quanto i soci rispondono alle richieste di disponibilità, quanto sono presenti e quanto la disponibilità dichiarata corrisponde alla presenza. Ogni socio vede soltanto i propri dati.

## Stato del documento

ID catalogo: `attendance-statistics`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

Le sei fasi del [piano di sviluppo](#piano-di-sviluppo) sono state sviluppate il 2026-11-28. Le sezioni che seguono descrivono il comportamento realizzato; [Contesto](#contesto) conserva la situazione di partenza, e le differenze dalla bozza sono in [Scelte dello sviluppo](#scelte-dello-sviluppo).

## Contesto

Prima di questa funzionalità disponibilità e presenze sono già registrate per ogni evento, ma Taurus non le aggrega. Il direttivo che vuole valutare l'organico reale delle sezioni, o motivare una [ripartizione dei compensi](event-payout-shares-spec.md), deve contarle evento per evento.

Nel codice di partenza:

- `calendar_event_availability` ha utente, risposta (`AVAILABLE` o `UNAVAILABLE`) e data della risposta. Una nuova risposta sovrascrive la precedente, quindi non esiste uno storico: `response_date` è la data dell'ultima modifica;
- `calendar_event_presence` ha utente, orario di arrivo e nota. Esistono solo righe di presenza, nessun valore «assente». Il registro si salva per sostituzione integrale e non dipende dalla disponibilità;
- gli eventi non hanno un tipo. Il solo dato simile è il profilo della preparazione (`PERFORMANCE`, `REHEARSAL`, `OTHER`), presente soltanto sugli eventi con un piano di preparazione;
- chi deve rispondere si deduce dai ruoli correnti: `ROLE_USER` per gli eventi `COMPLETE`, più `ROLE_USER_EXTERNAL` per quelli `PUBLIC`. La regola è ripetuta in `CalendarOperationProvider`, in `PreparationSnapshot.Participants.expected()` e nel frontend del calendario;
- i ruoli non hanno uno storico. Le date di ingresso e uscita dal tenant esistono soltanto in `public.tenant_user_membership` (`joined_at`, `left_at`);
- le tabelle di disponibilità e presenze non hanno indici che inizino da `user_id`;
- `chart.js` e il componente grafico di PrimeNG sono tra le dipendenze del frontend, ma non sono usati.

## Obiettivo

1. Mostrare per un periodo, per socio, per strumento e per tipo di evento:
   - il tasso di risposta alle richieste di disponibilità;
   - il tasso di presenza;
   - lo scarto tra disponibilità dichiarata e presenza.
2. Escludere dai tassi di presenza gli eventi senza registro delle presenze, indicandone il numero.
3. Far vedere a ogni socio le proprie statistiche, e a nessun altro quelle altrui.
4. Esportare le tabelle in CSV e XLSX.
5. Rendere esplicite finalità e limiti, perché sono dati personali che possono essere percepiti come controllo.

## Fuori scope

- Raccolta di dati nuovi: le statistiche usano solo disponibilità, presenze, ruoli, strumenti e date di appartenenza già registrati.
- Storico delle risposte, ritardi di risposta e puntualità: la risposta viene sovrascritta e l'orario d'arrivo si imposta al momento della spunta.
- Classifiche visibili ai soci, premi, avvisi automatici o notifiche basati sulle statistiche.
- Effetti automatici sulla ripartizione dei compensi.
- Tipo di evento come nuovo campo del calendario: vedi [Decisioni rinviate](#decisioni-rinviate).

## Decisioni

| Aspetto | Decisione |
| --- | --- |
| Attivazione | Nuova funzionalità tenant `ATTENDANCE_STATISTICS`, dipendente da `CALENDAR`, spenta per impostazione predefinita |
| Consultazione completa | Super Admin, Admin e Direttivo: il gruppo `RoleGroups.TENANT_MANAGERS`, che già registra le presenze |
| Consultazione personale | Ogni utente con ruolo `ROLE_USER` o `ROLE_USER_EXTERNAL`, solo sui propri dati |
| Periodo | Al più 12 mesi per consultazione, entro gli ultimi 36 mesi; entrambi i limiti sono configurabili |
| Eventi considerati | Eventi terminati nel periodo, non cancellati, non esclusi da una serie, in stato `COMPLETE` o `PUBLIC` |
| Chi era atteso | La regola del calendario applicata all'evento, limitata agli utenti già entrati e non ancora usciti dal tenant alla data dell'evento |
| Registro delle presenze | Un evento ha il registro se ha almeno una presenza oppure se la preparazione ha confermato il registro |
| Tipo di evento | Profilo della preparazione, oppure «Non indicato»; senza `EVENT_PREPARATION` il tipo non è disponibile |
| Strumento | Primo strumento del socio nell'ordine del profilo; per gli eventi con convocazione selettiva, lo strumento per cui il socio è convocato |
| Calcolo | Al momento della richiesta, con query aggregate; nessuna tabella di statistiche |
| Data d'ingresso | L'istante in cui l'utente è stato creato in Taurus o importato (`joined_at`), con un solo periodo di appartenenza per socio |
| Vista personale | Solo gli eventi che il chiamante vede nel calendario: per un utente esterno, gli eventi `PUBLIC` |

L'attivazione esplicita lascia al tenant, titolare del trattamento, la decisione di usare i dati per questa finalità, dopo aver aggiornato l'informativa ai soci se necessario.

Sono confermati i limiti di 12 mesi per consultazione e di 36 mesi nel passato, l'esclusione del Tesoriere dalla consultazione completa e il contenuto del dialogo di attivazione descritto in [Riservatezza](#riservatezza).

## Regole di calcolo

### Partecipanti attesi

Per ogni evento, l'insieme degli attesi è calcolato da `EventAudienceResolver`, che ha sostituito le tre copie della regola:

- utenti con ruolo `ROLE_USER` per gli eventi `COMPLETE`, più quelli con `ROLE_USER_EXTERNAL` per gli eventi `PUBLIC`;
- non eliminati e con appartenenza al tenant attiva alla data d'inizio dell'evento: `joined_at` non successivo e `left_at` assente o successivo.

I ruoli sono quelli correnti, perché non hanno uno storico: un socio diventato esterno conta come esterno anche per gli eventi passati.

La data d'ingresso è quella in cui l'utente è stato creato in Taurus o importato, non la data di ammissione all'associazione. Ogni socio ha un solo periodo di appartenenza: un rientro nel tenant sostituisce il periodo precedente. Un socio registrato dopo i primi eventi, o uscito e rientrato, non risulta atteso negli eventi precedenti, e le sue presenze lì sono «presenze non attese».

Le statistiche dichiarano nella pagina entrambi i limiti, ruoli correnti e data d'ingresso.

Con le [convocazioni nominali](event-convocations-spec.md), per gli eventi con convocazione selettiva gli attesi sono i convocati che facevano parte del tenant alla data dell'evento: il componente è lo stesso. Con `EVENT_CONVOCATIONS` spenta ogni evento torna a rivolgersi a tutta l'associazione, anche nelle statistiche.

### Indicatori per socio

Per un socio e un periodo:

| Indicatore | Definizione |
| --- | --- |
| Eventi attesi | eventi del periodo in cui il socio era atteso |
| Risposte | eventi attesi con una risposta di disponibilità |
| Tasso di risposta | risposte / eventi attesi |
| Eventi con registro | eventi attesi che hanno il registro delle presenze |
| Presenze | eventi con registro in cui il socio è presente |
| Tasso di presenza | presenze / eventi con registro |
| Disponibile e assente | eventi con registro in cui il socio ha risposto `AVAILABLE` e non è presente |
| Presente senza disponibilità | eventi con registro in cui il socio è presente senza aver risposto `AVAILABLE` |
| Affidabilità | eventi con registro in cui il socio ha risposto `AVAILABLE` ed è presente / eventi con registro in cui ha risposto `AVAILABLE` |
| Presenze non attese | presenze in eventi in cui il socio non era atteso |

Un tasso con denominatore zero non si mostra: la cella indica «—», non zero.

Una riga compare soltanto per chi ha almeno un evento atteso o una presenza non attesa: gli altri soci non hanno nulla da mostrare nel periodo.

### Raggruppamenti

- **Per strumento**: somma degli indicatori dei soci il cui primo strumento è quello indicato. Negli eventi con convocazione selettiva vale lo strumento della convocazione, quindi lo stesso socio può contare in due strumenti. Un socio senza strumenti finisce in «Senza strumento». Il filtro per strumento, invece, include ogni socio che ha lo strumento, in qualunque posizione.
- **Per tipo di evento**: gli stessi indicatori, calcolati sugli eventi di ciascun profilo. Senza la funzionalità `EVENT_PREPARATION` il raggruppamento non si mostra; chiederlo, o filtrare per tipo, risponde `400 calendar.statisticsGroup.invalid`. In questo caso non vale nemmeno la conferma del registro senza presenze, che appartiene alla preparazione.
- **Totali del periodo**: eventi considerati, eventi con registro, eventi senza registro, risposte attese e date, presenze.

### Copertura

La pagina mostra sempre quanti eventi del periodo non hanno il registro delle presenze, per esempio: «12 eventi su 40 non hanno presenze registrate: sono esclusi dai tassi di presenza.» Un elenco porta a quegli eventi, così il direttivo può completare i registri.

Un tasso di presenza calcolato su meno di tre eventi con registro mostra l'indicazione «dato poco significativo». Per strumenti e tipi contano gli eventi distinti, non la somma dei soci: una sezione di dieci persone in un solo evento resta poco significativa.

## Riservatezza

- La funzionalità è spenta finché un Super Admin non la attiva per il tenant. Il dialogo di attivazione ricorda che le statistiche trattano dati personali dei soci e che finalità e informativa vanno valutate dal tenant. Se lo stesso salvataggio disattiva altre funzionalità, il dialogo è uno solo e riporta entrambe le conseguenze.
- La pagina mostra in testa la finalità, con un testo fisso: «Le statistiche aiutano a organizzare l'attività e l'organico. Si basano soltanto su disponibilità e presenze registrate e possono essere incomplete.»
- Il socio vede sempre le proprie statistiche quando la funzionalità è attiva: le stesse informazioni che il direttivo vede su di lui, limitate agli eventi che può vedere nel calendario.
- Nessuna classifica è visibile ai soci. Le statistiche non generano notifiche, promemoria o voci della dashboard.
- Gli utenti eliminati o cancellati per GDPR non compaiono: le loro disponibilità e presenze sono già eliminate logicamente da `DataErasureService`.
- Il periodo massimo limita la profondità della consultazione. Non cambia la conservazione dei dati sottostanti, che resta quella del calendario.
- Le esportazioni contengono nomi e indicatori personali: rispondono con `Cache-Control: no-store` e generano una notifica agli amministratori.

## Autorizzazioni e tenant

| Operazione | Super Admin | Admin | Direttivo | Tesoriere | Archivista | Utente | Utente esterno |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Statistiche di tutti i soci | sì | sì | sì | no | no | no | no |
| Dettaglio per evento di un socio | sì | sì | sì | no | no | no | no |
| Esportazione | sì | sì | sì | no | no | no | no |
| Proprie statistiche | sì | sì | sì | sì | sì | sì | sì |

Un Tesoriere o un Archivista che è anche socio vede le proprie statistiche con il ruolo `ROLE_USER`. Le query lavorano solo nello schema del tenant attivo. La lettura delle date di appartenenza da `public.tenant_user_membership` filtra sempre per tenant.

## Modello dati

Nessuna tabella nuova. Migrazione tenant `20261128100001_attendance_statistics_indexes.xml`:

- `idx_calendar_event_availability_user (user_id, event_id) WHERE deleted = false`;
- `idx_calendar_event_presence_user (user_id, event_id) WHERE deleted = false`.

Migrazione pubblica `20261128100000_tenant_attendance_statistics_flag.xml`: colonna `public.tenant.attendance_statistics_enabled`, predefinita `false`. La funzionalità entra in `TenantFeature` con dipendenza da `CALENDAR` e nella [specifica dei flag](tenant-feature-flags-spec.md).

## API

| Metodo | Percorso | Uso |
| --- | --- | --- |
| `GET` | `/api/calendar-statistics/attendance` | totali, copertura e righe raggruppate |
| `GET` | `/api/calendar-statistics/attendance/members/{userId}` | dettaglio per evento di un socio |
| `GET` | `/api/calendar-statistics/attendance/uncovered-events` | eventi del periodo senza registro |
| `GET` | `/api/calendar-statistics/attendance/report` | esportazione `csv` o `xlsx` |
| `GET` | `/api/users/me/attendance-statistics` | proprie statistiche e dettaglio per evento |

Parametri comuni: `from`, `to` (date ISO, estremi compresi, nel fuso del tenant), `groupBy` (`MEMBER`, `INSTRUMENT`, `EVENT_TYPE`), `instrumentId`, `eventType` (`PERFORMANCE`, `REHEARSAL`, `OTHER`, `UNSPECIFIED`). Le proprie statistiche accettano soltanto il periodo.

`sort` vale per ogni raggruppamento e per l'esportazione, con `name` o uno degli indicatori: `expected`, `answers`, `responseRate`, `registeredEvents`, `presences`, `attendanceRate`, `availableAbsent`, `presentWithoutAvailability`, `reliability`, `unexpectedPresences`. Un tasso assente resta in fondo in entrambi i versi. `page` e `size` (al più 200) valgono per i soci: strumenti e tipi arrivano interi.

I tassi sono frazioni fra 0 e 1, `null` quando il denominatore è zero. Una data di fine futura è ammessa, ma contano solo gli eventi conclusi.

Le API di gestione stanno sotto `/api/calendar-statistics/**`, autorizzato per `TENANT_MANAGERS`, con `@RequiresTenantFeature(ATTENDANCE_STATISTICS)`. Tutte le risposte usano `Cache-Control: no-store`.

### Errori

| Stato | Chiave | Caso |
| --- | --- | --- |
| `400` | `calendar.statisticsPeriod.invalid` | date mancanti, non valide o con `from` successivo a `to` |
| `400` | `calendar.statisticsGroup.invalid` | raggruppamento o tipo di evento sconosciuto o non disponibile |
| `400` | `calendar.statisticsSort.invalid` | ordinamento per una colonna sconosciuta |
| `400` | `calendar.statisticsFormat.invalid` | formato di esportazione diverso da `csv` e `xlsx` |
| `403` | `tenantFeature.attendanceStatistics.disabled` | funzionalità spenta |
| `404` | `calendar.statisticsUser.notFound` | socio inesistente nel tenant |
| `422` | `calendar.statisticsPeriod.limit` | periodo oltre i 12 mesi o oltre i 36 mesi nel passato |

## Esportazione

Il report segue `FinanceReportService`. Contiene:

- tenant, periodo, raggruppamento, filtri, data di generazione e autore;
- la copertura del periodo;
- una riga per gruppo con gli indicatori e i conteggi usati per calcolarli.

Le celle di testo sono neutralizzate contro la formula injection. L'esportazione notifica Admin e Super Admin: «Calendario: statistiche delle presenze esportate» · «“Nome Cognome” ha esportato le statistiche dal 01/01/2027 al 31/12/2027.»

## Interfaccia

### Pagina di gestione

Voce **Statistiche presenze** nel menu del calendario, visibile ai gestori con la funzionalità attiva.

- Selettore del periodo con scorciatoie: ultimi 3 mesi, ultimi 12 mesi, anno solare.
- Riquadro della finalità e riquadro della copertura con il collegamento agli eventi senza registro.
- Schede **Soci**, **Strumenti** e **Tipi di evento**. Tabelle ordinabili con gli indicatori: i tassi in percentuale, i conteggi sempre accanto.
- Un grafico a barre per scheda con il tasso di presenza, con PrimeNG Chart caricato solo in questa pagina. Il grafico ripete la tabella e non la sostituisce, per l'accessibilità: segue l'ordine e la pagina delle righe, e dichiara quante non hanno una barra perché non hanno un tasso.
- Dal nome di un socio si apre il dettaglio per evento: data, evento, atteso, risposta, presenza.
- **Esporta** in CSV o XLSX.

### Profilo personale

Il riquadro **La mia partecipazione** mostra gli indicatori del socio per il periodo scelto e l'elenco dei suoi eventi. Non mostra confronti con gli altri soci né medie della sezione.

Conta ed elenca soltanto gli eventi che il socio vede nel calendario, con gli stessi stati di `/api/users/me/calendar-events`. Per un utente esterno sono i soli eventi `PUBLIC`: una sua presenza registrata su un evento riservato ai soci non compare nella vista personale, mentre i gestori la vedono nel dettaglio del socio tra le «presenze non attese».

## Prestazioni

- Una richiesta esegue un numero fisso di query aggregate, indipendente dal numero di soci ed eventi.
- Obiettivo: 12 mesi, 300 eventi e 200 soci entro 500 ms al `p95` in staging.
- Le righe dei soci sono paginate; totali e copertura si calcolano una volta per richiesta.

## Osservabilità

- `taurus.attendance_statistics.requests` per vista, raggruppamento ed esito;
- `taurus.attendance_statistics.duration` per vista e raggruppamento;
- log con tenant, periodo e raggruppamento, senza nomi né indicatori.

## Strategia di test

### Backend

- `EventAudienceResolverTest`:
  - attesi per stato dell'evento;
  - esclusione di chi non era ancora entrato o era già uscito;
  - stessa risposta del conteggio dei gestori, della preparazione e del calendario, la regola scelta nelle [convocazioni nominali](event-convocations-spec.md#decisioni).
- `AttendanceStatisticsServiceTest`:
  - ogni indicatore, con denominatori zero;
  - eventi senza registro esclusi dai tassi di presenza;
  - registro confermato senza presenze;
  - presenze non attese;
  - raggruppamenti per primo strumento e per profilo;
  - eventi cancellati, esclusi da una serie, in bozza.
- `AttendanceStatisticsIT`:
  - autorizzazioni per ruolo;
  - un socio non legge i dati di un altro;
  - vista personale di un utente esterno limitata agli eventi `PUBLIC`;
  - funzionalità e dipendenza;
  - limiti del periodo;
  - isolamento tra tenant;
  - utenti cancellati per GDPR esclusi;
  - esportazione con neutralizzazione;
  - numero di query fisso su un dataset realistico.

### Frontend

Spec della pagina, del dettaglio, del riquadro personale e del servizio: periodi, tassi con denominatore zero, copertura, etichette italiane, grafico con tabella equivalente.

## Criteri di accettazione

1. Con `ATTENDANCE_STATISTICS` spenta, nessuna API o pagina delle statistiche è raggiungibile.
2. I gestori vedono gli indicatori per socio, strumento e tipo di evento in un periodo di al più 12 mesi.
3. Gli eventi senza registro sono esclusi dai tassi di presenza e contati nella copertura.
4. Ogni socio vede soltanto le proprie statistiche.
5. Chi non era ancora entrato nel tenant non risulta atteso per gli eventi precedenti.
6. Le tre copie della regola sugli attesi sono sostituite da `EventAudienceResolver`, senza cambiare dashboard e preparazione, salvo la voce personale della dashboard che le [convocazioni nominali](event-convocations-spec.md#decisioni) allineano alla regola comune.
7. Nessuna classifica, notifica o voce della dashboard nasce dalle statistiche.
8. L'esportazione contiene periodo, filtri, autore e copertura e notifica gli amministratori.
9. Una richiesta usa un numero fisso di query.
10. La vista personale conta soltanto gli eventi che il chiamante vede nel calendario.

## Adozione

- Le migrazioni aggiungono due indici parziali e una colonna pubblica spenta.
- L'estrazione di `EventAudienceResolver` è un refactoring con un solo effetto visibile, la voce personale della dashboard che non compare più a chi gestisce il tenant senza `ROLE_USER`: va rilasciata e verificata per prima, perché anche le [convocazioni nominali](event-convocations-spec.md) la usano.
- Rollback: la versione precedente ignora indici e colonna.

## Piano di sviluppo

Lo sviluppo procede in sei fasi, ciascuna su un ramo verificato e unibile da solo. La funzionalità resta spenta per impostazione predefinita (`attendance_statistics_enabled = false`): API e pagine rispondono solo quando un Super Admin la attiva, quindi le fasi intermedie non cambiano nulla per i tenant.

Il piano presuppone il primo passo delle [convocazioni nominali](event-convocations-spec.md#adozione): `EventAudienceResolver` al posto delle tre regole attuali, con il solo effetto visibile sulla voce personale della dashboard. Quel passo è sviluppato dal 2026-11-23. Il componente si sviluppa una sola volta, in quel passo; le statistiche lo riusano e aggiungono soltanto la lettura alla data dell'evento. È anche l'ordine consigliato dal [report delle proposte](reports/nuove-funzionalita-proposte.md#ordine-consigliato), perché le convocazioni cambiano il calcolo degli attesi.

Le sei fasi sono state sviluppate insieme il 2026-11-28, dopo tutte le fasi delle convocazioni.

| Fase | Contenuto | Moduli | Dipende da | Dimensione |
| ---: | --- | --- | --- | --- |
| 1 | Funzionalità tenant, indici e attivazione | BE, FE | — | piccola |
| 2 | Attesi alla data dell'evento | BE | convocazioni, passo 1 | piccola |
| 3 | Calcolo e API aggregate | BE | 1, 2 | media |
| 4 | Dettagli, vista personale ed esportazione | BE | 3 | media |
| 5 | Pagina di gestione e riquadro personale | FE | 4 | media |
| 6 | Verifiche finali e chiusura | BE, FE, documentazione | 5 | piccola |

La fase 1 può procedere in parallelo al primo passo delle convocazioni.

### Fase 1: funzionalità tenant, indici e attivazione

- `TenantFeature.ATTENDANCE_STATISTICS`, con la dipendenza da `CALENDAR` accanto a quella di `EVENT_PREPARATION`. La chiave `tenantFeature.attendanceStatistics.disabled` nasce dalla famiglia già generata da `TenantFeatureService`.
- Colonna pubblica `tenant.attendance_statistics_enabled`, mappata in `Tenants`, `TenantsDTO`, `TenantFeaturesDTO` e `TenantsServiceImpl` come le altre funzionalità.
- Migrazione tenant con i due indici parziali che partono da `user_id`: oggi gli indici unici di disponibilità e presenze partono da `event_id`.
- Frontend: la funzionalità in `tenant-features.module.ts`, `tenants.module.ts` e `tenant-feature.service.ts`. Nel dettaglio del tenant, l'attivazione di questa sola funzionalità chiede conferma con il testo sui dati personali.
- Aggiornamento della specifica dei [flag per tenant](tenant-feature-flags-spec.md).
- Test: `TenantFeatureServiceTest` per la dipendenza.

### Fase 2: attesi alla data dell'evento

- `EventAudienceResolver` ha una seconda lettura per gli eventi passati:
  - utenti non eliminati, anche non attivi, con i ruoli correnti;
  - appartenenza al tenant attiva all'inizio dell'evento, letta da `public.tenant_user_membership` tramite l'identità dell'utente e sempre filtrata per tenant.
- La lettura attuale, usata da dashboard, preparazione e calendario, resta invariata: considera solo gli utenti attivi (`UsersRepository.findActiveUserRoles`) e nessuna data di appartenenza.
- Test: `EventAudienceResolverTest` per le due letture, con ingresso e uscita a cavallo dell'evento.

### Fase 3: calcolo e API aggregate

- `AttendanceStatisticsService` legge con un numero fisso di query:
  - eventi del periodo, terminati, non cancellati, non esclusi da una serie, `COMPLETE` o `PUBLIC`, tramite `idx_calendar_event_range`;
  - profilo e conferma del registro da `calendar_event_preparation`;
  - disponibilità e presenze degli eventi letti, con gli indici esistenti che partono da `event_id`;
  - utenti attesi e primo strumento (`user_instrument.display_order`).
- Gli indicatori si calcolano in memoria con il resolver, senza ripetere la regola in SQL. Il limite di 12 mesi tiene il volume entro poche decine di migliaia di righe.
- Registro delle presenze: almeno una presenza, oppure una conferma il cui hash coincide con quello del registro vuoto (`PreparationHashes.presence`). Una conferma superata da modifiche successive non vale.
- Raggruppamenti, copertura, indicazione «dato poco significativo», paginazione e ordinamento delle righe dei soci.
- `GET /api/calendar-statistics/attendance` con `@RequiresTenantFeature(ATTENDANCE_STATISTICS)`, un matcher per `RoleGroups.tenantManagers()` in `SecurityConfiguration` e `Cache-Control: no-store`.
- Limiti di 12 e 36 mesi in `ApplicationProperties`, con validazione all'avvio.
- Codici d'errore nel [catalogo](application-errors-standard.md) e messaggi del frontend nello stesso commit: `check-error-catalog.mjs` rifiuta un codice del backend senza messaggio.
- Metriche `taurus.attendance_statistics.requests` e `taurus.attendance_statistics.duration`.
- Test: `AttendanceStatisticsServiceTest` per indicatori, denominatori zero, registro confermato senza presenze e raggruppamenti.

### Fase 4: dettagli, vista personale ed esportazione

- `GET /attendance/members/{userId}` e `GET /attendance/uncovered-events`.
- `GET /api/users/me/attendance-statistics`, con un matcher dedicato come per `/api/users/me/calendar-events`. Usa i nuovi indici che partono da `user_id`. Conta ed elenca soltanto gli eventi che il chiamante vede nel calendario, con gli stessi stati di `/api/users/me/calendar-events`.
- Esportazione CSV e XLSX sul modello di `FinanceReportService`, con le celle di testo neutralizzate. La neutralizzazione di `OnboardingReportService.safe` va estratta in un componente condiviso: lo prevede anche il piano delle [quote associative](membership-fees-spec.md#piano-di-sviluppo), e la estrae la voce che arriva prima.
- Notifica dell'esportazione ad Admin e Super Admin. `NotificationFeaturePolicy` la lega ad `ATTENDANCE_STATISTICS`.
- Test: IT per le autorizzazioni, per un socio che legge solo i propri dati, per la vista personale di un utente esterno e per l'esportazione con neutralizzazione.

### Fase 5: pagina di gestione e riquadro personale

- Rotta `calendar/statistics`, dichiarata prima di `:id` in `calendar-events.routes.ts` come `uid/:uid`, con `tenant-feature.guard`.
- Nuova voce **Statistiche presenze** accanto a **Calendario** nel menu, che oggi ha una sola voce per il calendario.
- Pagina con periodo, finalità, avviso su ruoli correnti e data d'ingresso, copertura, schede, tabelle, dettaglio del socio ed **Esporta**. Il grafico usa PrimeNG Chart, caricato solo in questa pagina: `chart.js` è già tra le dipendenze e non è usato altrove.
- Riquadro **La mia partecipazione** nel profilo.
- Passo della guida con `requires: [ATTENDANCE_STATISTICS]` e nuova revisione del catalogo della guida.
- Per i componenti PrimeNG si consulta `docs/llms-full.md`.
- Test: spec della pagina, del dettaglio, del riquadro personale e del servizio.

### Fase 6: verifiche finali e chiusura

- `AttendanceStatisticsIT` con gli scenari della [strategia di test](#strategia-di-test). Il numero di query si misura sul dataset della dashboard operativa: 700 eventi e 73.500 risposte.
- Verifica che gli utenti cancellati per GDPR non compaiano: `DataErasureService` elimina logicamente disponibilità e presenze ed elimina l'utente.
- Aggiornamento della [specifica delle convocazioni](event-convocations-spec.md#statistiche-delle-presenze) e voce nel [runbook dei test](runbook-test.md).
- Catalogo: stato `implemented`, prove e soglie di copertura aggiornate.
- Verifiche: `./mvnw verify -Dtaurus.test.requireDocker=true`, `npm run test:coverage`, `npm run build` e i validatori del catalogo.

### Scelte dello sviluppo

| Punto | Bozza | Realizzato |
| --- | --- | --- |
| Raggruppamento per strumento di convocazione | rinviato al secondo passo delle convocazioni | Compreso: le convocazioni erano già sviluppate |
| Ordinamento | solo righe dei soci | Tutte le schede e l'esportazione, perché le tabelle sono tutte ordinabili |
| Errori | cinque chiavi | Anche `calendar.statisticsSort.invalid` e `calendar.statisticsFormat.invalid`, per i due parametri che la bozza non copriva |
| Metriche | richieste per raggruppamento ed esito | Anche per vista: gestione, dettaglio, eventi senza registro, esportazione e profilo hanno tempi diversi |
| Dettaglio di una persona | un evento per riga | Solo gli eventi in cui la persona era attesa o presente |
| Utente senza profilo nel tenant | non descritto | Il riquadro personale è vuoto, senza errore |
| Preparazione spenta | «Non indicato» | Tipo non disponibile, e conferma del registro ignorata |
| Neutralizzazione delle celle | da estrarre | Già estratta in `SpreadsheetCells` dalle quote associative; le statistiche vi aggiungono la scrittura CSV |

Misure di `AttendanceStatisticsIT` in locale, su 700 eventi e 73.500 risposte: con 200 soci e 301 eventi nel periodo, la pagina esegue 8 query e risponde in circa 200 ms al `p95`; il dettaglio di un socio in circa 40 ms. La misura in staging resta da fare.

### Punti di attenzione

- **Due letture degli attesi.** La regola attuale considera solo gli utenti attivi. Le statistiche devono contare anche i soci oggi non attivi per gli eventi in cui facevano parte del tenant. Per questo il resolver ha due letture e il criterio di accettazione 6 resta soddisfatto: la lettura alla data dell'evento non tocca dashboard e preparazione.
- **Costo delle query.** La vista di gestione parte dagli eventi e usa gli indici esistenti; i nuovi indici servono alla vista personale e al dettaglio del socio. Il calcolo in memoria dipende dal numero di eventi e di attesi del periodo, non dall'intero storico.

## Decisioni rinviate

- Tipo di evento come campo del calendario e della serie, scelto alla creazione e indipendente dalla preparazione.
- Storico delle risposte di disponibilità, per misurare ritardi e cambi di risposta.
- Assenze giustificate, che oggi non hanno un dato.
- Uso delle statistiche come criterio facoltativo della ripartizione dei compensi.

## Requisiti aperti

Nessuno: le decisioni sono raccolte nella sezione [Decisioni](#decisioni).
