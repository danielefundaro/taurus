# Statistiche delle presenze

Una pagina per amministratori e direttivo che mostra, per un periodo, quanto i soci rispondono alle richieste di disponibilità, quanto sono presenti e quanto la disponibilità dichiarata corrisponde alla presenza. Ogni socio vede soltanto i propri dati.

## Stato del documento

ID catalogo: `attendance-statistics`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

Disponibilità e presenze sono già registrate per ogni evento, ma Taurus non le aggrega. Il direttivo che vuole valutare l'organico reale delle sezioni, o motivare una [ripartizione dei compensi](event-payout-shares-spec.md), deve contarle evento per evento.

Nel codice attuale:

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
| Tipo di evento | Profilo della preparazione, oppure «Non indicato» |
| Strumento | Primo strumento del socio nell'ordine del profilo |
| Calcolo | Al momento della richiesta, con query aggregate; nessuna tabella di statistiche |

L'attivazione esplicita lascia al tenant, titolare del trattamento, la decisione di usare i dati per questa finalità, dopo aver aggiornato l'informativa ai soci se necessario.

## Regole di calcolo

### Partecipanti attesi

Per ogni evento, l'insieme degli attesi è calcolato da un nuovo componente `EventAudienceResolver`, che sostituisce le tre copie della regola attuale:

- utenti con ruolo `ROLE_USER` per gli eventi `COMPLETE`, più quelli con `ROLE_USER_EXTERNAL` per gli eventi `PUBLIC`;
- non eliminati e con appartenenza al tenant attiva alla data d'inizio dell'evento: `joined_at` non successivo e `left_at` assente o successivo.

I ruoli sono quelli correnti, perché non hanno uno storico: un socio diventato esterno conta come esterno anche per gli eventi passati. Le statistiche lo dichiarano nella pagina.

Con le [convocazioni nominali](event-convocations-spec.md), per gli eventi con convocazione selettiva gli attesi diventano i convocati: il componente è lo stesso.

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

### Raggruppamenti

- **Per strumento**: somma degli indicatori dei soci il cui primo strumento è quello indicato. Un socio senza strumenti finisce in «Senza strumento». Il filtro per strumento, invece, include ogni socio che ha lo strumento, in qualunque posizione.
- **Per tipo di evento**: gli stessi indicatori, calcolati sugli eventi di ciascun profilo. Senza la funzionalità `EVENT_PREPARATION` tutti gli eventi sono «Non indicato» e il raggruppamento non si mostra.
- **Totali del periodo**: eventi considerati, eventi con registro, eventi senza registro, risposte attese e date, presenze.

### Copertura

La pagina mostra sempre quanti eventi del periodo non hanno il registro delle presenze, per esempio: «12 eventi su 40 non hanno presenze registrate: sono esclusi dai tassi di presenza.» Un elenco porta a quegli eventi, così il direttivo può completare i registri.

Un tasso di presenza calcolato su meno di tre eventi con registro mostra l'indicazione «dato poco significativo».

## Riservatezza

- La funzionalità è spenta finché un Super Admin non la attiva per il tenant. Il dialogo di attivazione ricorda che le statistiche trattano dati personali dei soci e che finalità e informativa vanno valutate dal tenant.
- La pagina mostra in testa la finalità, con un testo fisso: «Le statistiche aiutano a organizzare l'attività e l'organico. Si basano soltanto su disponibilità e presenze registrate e possono essere incomplete.»
- Il socio vede sempre le proprie statistiche quando la funzionalità è attiva: le stesse informazioni che il direttivo vede su di lui.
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

Nessuna tabella nuova. Migrazione tenant `yyyyMMddHHmmss_attendance_statistics_indexes.xml`:

- `idx_calendar_event_availability_user (user_id, event_id) WHERE deleted = false`;
- `idx_calendar_event_presence_user (user_id, event_id) WHERE deleted = false`.

Migrazione pubblica `yyyyMMddHHmmss_tenant_attendance_statistics_flag.xml`: colonna `public.tenant.attendance_statistics_enabled`, predefinita `false`. La funzionalità entra in `TenantFeature` con dipendenza da `CALENDAR` e nella [specifica dei flag](tenant-feature-flags-spec.md).

## API

| Metodo | Percorso | Uso |
| --- | --- | --- |
| `GET` | `/api/calendar-statistics/attendance` | totali, copertura e righe raggruppate |
| `GET` | `/api/calendar-statistics/attendance/members/{userId}` | dettaglio per evento di un socio |
| `GET` | `/api/calendar-statistics/attendance/uncovered-events` | eventi del periodo senza registro |
| `GET` | `/api/calendar-statistics/attendance/report` | esportazione `csv` o `xlsx` |
| `GET` | `/api/users/me/attendance-statistics` | proprie statistiche e dettaglio per evento |

Parametri comuni: `from`, `to` (date ISO), `groupBy` (`MEMBER`, `INSTRUMENT`, `EVENT_TYPE`), `instrumentId`, `eventType`, paginazione e ordinamento per le righe dei soci.

Le API di gestione stanno sotto `/api/calendar-statistics/**`, autorizzato per `TENANT_MANAGERS`, con `@RequiresTenantFeature(ATTENDANCE_STATISTICS)`. Tutte le risposte usano `Cache-Control: no-store`.

### Errori

| Stato | Chiave | Caso |
| --- | --- | --- |
| `400` | `calendar.statisticsPeriod.invalid` | date mancanti, non valide o con `from` successivo a `to` |
| `400` | `calendar.statisticsGroup.invalid` | raggruppamento sconosciuto o non disponibile |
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
- Un grafico a barre per scheda, con PrimeNG Chart caricato solo in questa pagina. Il grafico ripete la tabella e non la sostituisce, per l'accessibilità.
- Dal nome di un socio si apre il dettaglio per evento: data, evento, atteso, risposta, presenza.
- **Esporta** in CSV o XLSX.

### Profilo personale

Il riquadro **La mia partecipazione** mostra gli indicatori del socio per il periodo scelto e l'elenco dei suoi eventi. Non mostra confronti con gli altri soci né medie della sezione.

## Prestazioni

- Una richiesta esegue un numero fisso di query aggregate, indipendente dal numero di soci ed eventi.
- Obiettivo: 12 mesi, 300 eventi e 200 soci entro 500 ms al `p95` in staging.
- Le righe dei soci sono paginate; totali e copertura si calcolano una volta per richiesta.

## Osservabilità

- `taurus.attendance_statistics.requests` per raggruppamento ed esito;
- `taurus.attendance_statistics.duration`;
- log con tenant, periodo e raggruppamento, senza nomi né indicatori.

## Strategia di test

### Backend

- `EventAudienceResolverTest`:
  - attesi per stato dell'evento;
  - esclusione di chi non era ancora entrato o era già uscito;
  - stessa risposta delle tre regole attuali, che il componente sostituisce.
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
6. Le tre copie della regola sugli attesi sono sostituite da `EventAudienceResolver`, senza cambiare dashboard e preparazione.
7. Nessuna classifica, notifica o voce della dashboard nasce dalle statistiche.
8. L'esportazione contiene periodo, filtri, autore e copertura e notifica gli amministratori.
9. Una richiesta usa un numero fisso di query.

## Adozione

- Le migrazioni aggiungono due indici parziali e una colonna pubblica spenta.
- L'estrazione di `EventAudienceResolver` è un refactoring senza effetti visibili: va rilasciata e verificata per prima, perché anche le [convocazioni nominali](event-convocations-spec.md) la usano.
- Rollback: la versione precedente ignora indici e colonna.

## Decisioni rinviate

- Tipo di evento come campo del calendario e della serie, scelto alla creazione e indipendente dalla preparazione.
- Storico delle risposte di disponibilità, per misurare ritardi e cambi di risposta.
- Assenze giustificate, che oggi non hanno un dato.
- Uso delle statistiche come criterio facoltativo della ripartizione dei compensi.

## Requisiti aperti

- Confermare con chi segue la privacy dei tenant il testo del dialogo di attivazione e l'eventuale aggiornamento dell'informativa.
- Confermare i limiti di 12 mesi per consultazione e di 36 mesi nel passato.
- Confermare che il Tesoriere non debba vedere le statistiche di tutti i soci.
