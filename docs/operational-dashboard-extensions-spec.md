# Nuove voci della dashboard operativa

Estende la [Dashboard operativa trasversale](operational-dashboard-spec.md) con tre voci che fanno emergere lavoro oggi invisibile. Contratto, ordinamento, risposta parziale, autorizzazioni e principi della dashboard restano quelli della specifica di base.

## Stato del documento

ID catalogo: `operational-dashboard-extensions`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

La specifica di base elenca tra le [evoluzioni successive compatibili](operational-dashboard-spec.md#evoluzioni-successive-compatibili):

- eventi economici con importi ancora da incassare o pagare;
- richieste GDPR da lavorare;
- media in stato `MIGRATION_PENDING` o `FAILED`;
- processi di caricamento degli spartiti bloccati.

La verifica nel codice cambia due di queste voci.

- **Media.** `MediaAssetStatus.FAILED` non viene assegnato da nessun punto del codice. `MIGRATION_PENDING` lo imposta solo la migrazione dei media esistenti e si risolve da solo alla prima lettura del file, in `READY` o `INVALID`. Nessuna pagina elenca i media per stato. La voce non entra in questa specifica: vedi [Voce esclusa](#voce-esclusa-media-in-errore).
- **Caricamenti bloccati.** `UploadJobRecovery` porta già in `ERROR` i job fermi in `TO_PROCESS` o `IN_PROGRESS` da più di 30 minuti (`stale-after`). Un caricamento bloccato diventa quindi un caricamento non riuscito, e la voce conta quelli. Oggi però un job in `ERROR` si può solo ritentare: serve anche un comando per archiviarlo.

Il codice ammette anche il Direttivo (`ROLE_BOARD`) dove la specifica di base nomina Super Admin e Admin: i gruppi sono `RoleGroups.tenantManagers()`, `financeManagers()` e `catalogueManagers()`. Questa specifica indica il Direttivo in modo esplicito.

## Obiettivo

Aggiungere tre voci, ciascuna derivata dal dominio autorevole e senza stato persistito proprio:

1. `FINANCE_EVENTS_OPEN`: eventi conclusi con importi ancora da incassare o da pagare;
2. `INVENTORY_ERASURES_PENDING`: richieste di cancellazione dei dati in attesa della riconsegna del materiale;
3. `CATALOGUE_UPLOADS_FAILED`: caricamenti di spartiti non riusciti.

Ogni voce porta a una pagina già filtrata, dove l'elenco coincide con il conteggio.

La specifica allinea anche le posizioni aperte della gestione economica, che oggi contano gli eventi cancellati: vedi [Posizioni aperte della gestione economica](#posizioni-aperte-della-gestione-economica).

## Fuori ambito

- Media in errore o in attesa di migrazione.
- Una voce per i preventivi superati (`OVERPAID_OR_OVERRUN`): non è un importo da incassare o da pagare.
- Elaborazioni del riconoscimento ottico delle parti, che hanno un job e notifiche propri.
- Preferenze personali per nascondere i gruppi informativi.
- Aggiornamento in tempo reale.
- Nuove tabelle, compresa una lista generica di attività.

## Catalogo delle nuove voci

### Economia degli eventi: `FINANCE_EVENTS_OPEN`

Destinatari: Super Admin, Admin, Direttivo e Tesoriere (`RoleGroups.financeManagers()`), con le funzionalità `FINANCE` e `CALENDAR`.

Regola:

- evento non cancellato e non escluso da una serie;
- `end_date` precedente all'istante corrente e non più vecchia di `finance-event-look-back-days`, predefinito 365;
- residuo da incassare (compenso previsto meno incassi) oppure residuo da pagare (somma dei costi meno spese) maggiore di zero.

I residui seguono la regola di `FinanceService.economicStatus`: compenso nullo vale zero, incassi e spese sono i movimenti `INCOME` ed `EXPENSE` collegati all'evento. Un residuo negativo non compensa l'altro: si sommano solo i residui positivi, come nel riepilogo della gestione economica.

Le posizioni aperte della gestione economica oggi comprendono anche gli eventi cancellati. Questa specifica le allinea alla voce: vedi [Posizioni aperte della gestione economica](#posizioni-aperte-della-gestione-economica).

Il riquadro «Posizioni aperte degli eventi» usa il periodo scelto nella pagina, che parte dal 1° gennaio dell'anno in corso, e conta gli eventi che cadono nel periodo o hanno movimenti nel periodo. La voce usa invece una finestra mobile di `finance-event-look-back-days`. Nei primi mesi dell'anno la voce può quindi contare eventi dell'anno precedente che il riquadro mostra solo cambiando periodo.

La finestra predefinita di 365 giorni è voluta. Un residuo più vecchio esce dalla dashboard, dove altrimenti resterebbe per sempre se non venisse mai saldato, ma rimane consultabile nella scheda Eventi della gestione economica, che non ha un periodo predefinito. Una finestra mobile evita anche che la voce si svuoti il 1° gennaio, come farebbe un limite sull'anno solare.

Conteggio principale: eventi coinvolti.

Descrizione: i totali dei residui positivi nella valuta della gestione economica e l'evento concluso da più tempo, omettendo la parte pari a zero. Per esempio: «Da incassare: 1.200,00 €; da pagare: 350,00 €. Il più vecchio è “Concerto di Natale” del 22/12/2025.»

Severità:

- `WARNING` se l'evento più vecchio è terminato da più di `finance-event-warning-days`, predefinito 30;
- `INFO` negli altri casi.

`dueAt`: fine dell'evento più vecchio.

Titolo «Eventi con importi da saldare», azione «Apri eventi», collegamento `/finance?tab=events&attention=open-positions`.

#### Deduplicazione con il follow-up degli eventi

`EVENT_FOLLOW_UP_REQUIRED` conta gli eventi terminati negli ultimi 30 giorni con la chiusura `TO_CLOSE`, ed è visibile ai gestori del tenant con la funzionalità `EVENT_PREPARATION`. Un evento con un residuo positivo non è `SETTLED`: se il suo piano richiede la chiusura economica, la riga di follow-up lo conta già.

Per chi vede anche quella riga, la voce economica non conta gli eventi che soddisfano insieme:

- terminati negli ultimi 30 giorni;
- con un piano che richiede la chiusura economica (`financial_closure_required`);
- senza una conferma «nessun movimento previsto» registrata.

La regola si calcola nella stessa query, senza valutare la preparazione. Può lasciare un evento in entrambe le righe, per esempio con una conferma registrata ma non più corrente, ma non può toglierlo da tutte e due. Il Tesoriere non vede il follow-up e riceve sempre l'elenco completo.

### Inventario: `INVENTORY_ERASURES_PENDING`

Destinatari: Super Admin, Admin e Direttivo (`RoleGroups.tenantManagers()`), con la funzionalità `INVENTORY`.

Regola: richieste `inventory_erasure_request` non cancellate nello stato `PENDING_INVENTORY_RESOLUTION`. Sono le richieste di cancellazione dei dati di un utente che ha ancora materiale in carico, create da `DataErasureService.requestInventoryAwareErasure`.

Conteggio principale: richieste in attesa.

Descrizione: soltanto la data della richiesta più vecchia, per esempio «La richiesta più vecchia è del 03/11/2026.» Nessun nome, e-mail o identificativo della persona.

Severità:

- `DANGER` se la richiesta più vecchia supera `inventory-erasure-warning-days`, predefinito 21;
- `WARNING` negli altri casi.

La soglia predefinita di 21 giorni anticipa il termine di un mese, prorogabile, che il GDPR (art. 12, par. 3) dà per rispondere a una richiesta dell'interessato. La voce diventa `DANGER` almeno una settimana prima della scadenza, così resta il tempo per completare la richiesta o comunicare la proroga. È un promemoria operativo, non una valutazione di conformità.

- La richiesta non si chiude da sola: dopo la riconsegna del materiale un amministratore la completa dal riquadro dell'inventario (`InventoryErasureService.complete`).
- Il termine di un mese si può prorogare di due mesi se necessario, informando l'interessato della proroga e dei motivi entro il primo mese. Se l'attesa della riconsegna giustifichi la proroga, e cosa comunicare alla persona, lo valuta chi segue la privacy del tenant.
- `inventory-erasure-warning-days` è una proprietà dell'installazione: vale per tutti i tenant e non si sceglie tenant per tenant.

`dueAt`: istante della richiesta più vecchia.

Titolo «Cancellazioni in attesa di riconsegna», azione «Gestisci», collegamento `/inventory?attention=erasure-requests`.

Una richiesta resta in attesa anche se la funzionalità `INVENTORY` viene spenta, ma in quel caso la voce non compare, come tutto il dominio Inventario. Il limite resta documentato qui e non si risolve con questa specifica.

### Catalogo: `CATALOGUE_UPLOADS_FAILED`

Destinatari: Super Admin, Admin, Direttivo e Archivista (`RoleGroups.catalogueManagers()`). Il catalogo non dipende da una funzionalità del tenant.

Regola:

- job `upload_job` non cancellati nello stato `ERROR`;
- del brano non cancellato;
- con ultimo aggiornamento (`coalesce(edit_date, insert_date)`) entro `upload-failure-look-back-days`, predefinito 30.

Sono compresi i job chiusi da `UploadJobRecovery` perché fermi in coda o in elaborazione. I job in `TO_PROCESS` o `IN_PROGRESS` non sono contati: sono nel normale tempo di elaborazione.

Conteggio principale: brani con almeno un caricamento non riuscito. `relatedCount`: numero di caricamenti non riusciti.

Descrizione: il brano del caricamento più recente, per esempio «Il più recente riguarda il brano “Marcia trionfale”.»

Severità: `WARNING`. `dueAt`: nullo, perché non c'è una scadenza.

Titolo «Caricamenti di spartiti non riusciti», azione «Rivedi caricamenti», collegamento `/tracks?attention=upload-failed`.

La voce scompare quando ogni caricamento contato è stato:

- ritentato con successo (`DONE`);
- archiviato con il nuovo comando **Archivia**;
- oppure è uscito dalla finestra temporale.

### Nuovo dominio `CATALOGUE`

`DashboardDomain` riceve `CATALOGUE`, dichiarato dopo `CALENDAR`. L'ordine funzionale diventa: conformità, calendario, catalogo, inventario, economia, notifiche. L'ordine relativo dei domini esistenti non cambia.

`CatalogueOperationProvider` implementa `DashboardOperationProvider` con le stesse regole degli altri provider:

- transazione `readOnly` propria;
- verifica delle autorità prima delle query;
- nessuna scrittura.

Un suo errore produce `PARTIAL` con `CATALOGUE` in `unavailableDomains`.

## Matrice per autorità delle nuove voci

| Voce | Super Admin | Admin | Direttivo | Tesoriere | Archivista | Utente | Utente esterno |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Eventi con importi da saldare | sì | sì | sì | sì | no | no | no |
| Cancellazioni in attesa di riconsegna | sì | sì | sì | no | no | no | no |
| Caricamenti di spartiti non riusciti | sì | sì | sì | no | sì | no | no |

La matrice vale con le funzionalità del tenant richieste da ciascuna voce.

## Pagine di destinazione

| Percorso | Comportamento |
| --- | --- |
| `/finance?tab=events&attention=open-positions` | scheda Eventi con i soli eventi contati dalla voce per chi la apre, paginati sul server |
| `/inventory?attention=erasure-requests` | vista amministrativa con il riquadro «Cancellazioni GDPR in attesa di riconsegna» in evidenza e il focus sul riquadro; se nel frattempo le richieste sono state completate, un avviso lo dice |
| `/tracks?attention=upload-failed` | elenco dei brani con caricamenti contati dalla voce, dal fallimento più recente |

I tre percorsi entrano nell'allowlist per tipo di `OperationalDashboardService` e nella copia dell'allowlist in `operations-widget.component.ts`.

Le pagine mostrano che il filtro è attivo e offrono il comando per toglierlo. Un valore di `attention` sconosciuto viene ignorato e produce la vista predefinita.

### Elenchi uguali ai conteggi

Come per gli eventi della preparazione, le pagine non ricalcolano i criteri nel client:

- **Economia**: `GET /api/finance/events` accetta `attention=open-positions` e applica la stessa selezione della voce, compresa la deduplicazione per il chiamante, con le finestre calcolate nel fuso del tenant come la voce. L'endpoint resta riservato ai gestori economici con `FINANCE` e `CALENDAR`.
- **Brani**: `GET /api/dashboard/operations/tracks?attention=upload-failed` restituisce gli identificativi dei brani contati, ordinati dal caricamento più recente. È riservato ai gestori del catalogo. L'elenco legge quei brani con una sola richiesta `id.in` e li pagina nel client, nell'ordine della voce: sono al più i brani con un caricamento non riuscito negli ultimi 30 giorni. In questa vista la ricerca per nome resta attiva, l'ordinamento scelto no.

Un valore di `attention` diverso da quelli ammessi risponde `400 dashboard.attention.invalid`, la chiave già usata per gli eventi.

Per la voce sulle cancellazioni la pagina non filtra: il riquadro elenca già tutte e sole le richieste in attesa.

### Comando «Archivia» sui caricamenti

Nella scheda **File PDF** del brano, un caricamento in `ERROR` ha, accanto a **Riprova**, il comando **Archivia** con conferma.

```http
POST /api/tracks/{id}/upload-jobs/{jobId}/dismiss
```

- Riservato ai gestori del catalogo, come il nuovo tentativo.
- Porta il job a `deleted = true` con autore e istante nelle colonne di audit. Non elimina il file caricato, che segue le regole di conservazione dei [media](media-asset-spec.md).
- Su un job inesistente o di un altro brano risponde `404 track.upload.notFound`.
- Su un job non in `ERROR` risponde `409 track.upload.notDismissible`, messaggio «Si archivia soltanto un'elaborazione non riuscita».
- Se lo stato cambia durante il comando risponde `409 track.upload.versionConflict`.

## Posizioni aperte della gestione economica

Oggi le posizioni aperte si calcolano in `FinanceService.eventLines`, che legge tutti gli eventi con `eventRepository.findAll()`. `CalendarEvents` non ha una restrizione sulle righe cancellate, quindi il calcolo comprende anche gli eventi cancellati; un evento escluso da una serie è sempre anche cancellato. Un evento annullato con un compenso previsto e nessun incasso resta così «da incassare», mentre la scheda Eventi (`FinanceService.findEvents`) lo esclude.

Le posizioni aperte escludono gli eventi cancellati in:

- riquadro «Posizioni aperte degli eventi» del riepilogo della sezione Economia (`GET /api/finance/dashboard`);
- posizioni evento del riepilogo annuale (`GET /api/finance/years/{year}/summary`, scheda Esercizi);
- rendiconto annuale (`GET /api/finance/reports/annual`), che deriva dal riepilogo annuale.

Riquadro, riepilogo annuale, scheda Eventi e voce della dashboard contano così gli stessi eventi.

Cambiano solo i residui previsti. I movimenti collegati a un evento cancellato restano registrati e continuano a contare in entrate, uscite, saldi e libro cassa.

Il rendiconto per evento (`GET /api/finance/reports/events`) elenca le righe economiche di tutti gli eventi del periodo, non le sole posizioni aperte. Esclude gli eventi cancellati senza movimenti collegati, che non hanno nulla da rendicontare. Un evento cancellato con almeno un movimento collegato e non cancellato resta invece nel rendiconto, perché quei movimenti sono stati registrati davvero. La sua riga somma, come oggi, tutti i movimenti collegati all'evento, di qualsiasi data.

## Configurazione

```yaml
application:
  dashboard:
    finance-event-look-back-days: 365
    finance-event-warning-days: 30
    inventory-erasure-warning-days: 21
    upload-failure-look-back-days: 30
```

Validazione all'avvio, come per le soglie esistenti:

- valori maggiori o uguali a zero e al più 366;
- `finance-event-warning-days` non superiore a `finance-event-look-back-days`.

Con un valore non valido l'applicazione non parte e il messaggio nomina la proprietà.

## Query e prestazioni

Ogni voce usa una sola query aggregata, che restituisce conteggi, importi e la data più vecchia senza caricare entità.

- **Economia**: una query sugli eventi conclusi nella finestra con sottoquery aggregate per costi, incassi e spese, e la condizione di deduplicazione sul piano di preparazione quando applicabile. Restituisce numero di eventi, somme dei residui positivi, fine e nome dell'evento più vecchio. Oggi lo stato economico si calcola evento per evento in memoria (`FinanceService.findEvents`, `eventLines`): la dashboard non deve usare quel percorso.
- **Cancellazioni**: conteggio e minimo `requested_at` sulle richieste in attesa.
- **Caricamenti**: conteggio dei brani e dei job e brano del job più recente.

Il bilancio sale di tre query: al più 15 per la richiesta completa con la preparazione spenta, più le 8 fisse della preparazione quando è attiva. Prima delle nuove voci la misura era di 11 query. `OperationalDashboardIT` aggiorna l'asserzione e aggiunge al dataset realistico:

- un compenso previsto su un evento ogni quattro;
- 60 richieste di cancellazione, 40 delle quali in attesa;
- 300 brani con 5.000 job di caricamento in stati diversi, uno su venticinque in errore e alcuni archiviati.

Gli obiettivi restano quelli della specifica di base: p95 sotto 500 ms, provider sotto 200 ms, risposta sotto 32 kB.

Misura del 2026-11-20 su PostgreSQL in Docker, con quel dataset: 14 query per la richiesta completa, p95 di 178 ms, p95 del provider più lento (inventario) di 25 ms, risposta di 3,5 kB. Nei piani generici la query economica usa `idx_calendar_event_range` e `idx_financial_movement_event_date`; caricamenti e cancellazioni leggono le tabelle in sequenza, con costi trascurabili a questi volumi. Nessun indice nuovo è quindi necessario. Restano candidati, se i volumi crescono:

- `upload_job(status, edit_date)` parziale sulle righe non cancellate;
- `inventory_erasure_request(status, requested_at)`;
- `calendar_event_cost(event_id)`, oggi assente: la somma dei costi legge la tabella per ogni evento candidato.

Un test di coerenza confronta, su eventi con compenso, costi, incassi parziali e saldi, i residui calcolati dalla query con quelli del riepilogo economico dell'evento (`FinanceService.eventSummary`, che applica `economicStatus`), e controlla che la scheda Eventi filtrata elenchi gli stessi eventi.

## Contenuti e privacy

- La voce sulle cancellazioni non espone nomi, e-mail o identificativi delle persone: solo numero e data.
- La voce economica non espone descrizioni, controparti o movimenti: solo totali e nome dell'evento più vecchio, già visibile ai gestori economici.
- La voce del catalogo nomina un brano, già visibile ai gestori del catalogo.
- Nessuna voce espone tenant, subject o identificativi tecnici nella `key`.

## Frontend

- `module/operational-dashboard.ts`: nuovi tipi e dominio `CATALOGUE`. Il widget non nomina i domini non disponibili, ma mostra un avviso generico: il nuovo dominio non richiede un'etichetta.
- `operations-widget.component.ts`: nuovi percorsi nell'allowlist.
- `finance.component.ts`: lettura di `tab=events&attention=open-positions`, filtro attivo con comando per toglierlo. Oggi i filtri della scheda Eventi non si leggono dall'URL.
- `inventory.component.ts`: valore `erasure-requests` letto a parte dagli altri filtri, perché non filtra l'elenco: evidenza e focus sul riquadro, nella sola vista amministrativa.
- Elenco dei brani: lettura di `attention=upload-failed` e paginazione degli identificativi ricevuti.
- Dettaglio del brano: comando **Archivia** con conferma sui caricamenti in `ERROR`.

## Osservabilità

Le metriche esistenti coprono le nuove voci senza nuovi nomi:

- `taurus.dashboard.provider.failures` riceve il tag `domain=CATALOGUE`;
- la summary dei gruppi conta anche le nuove righe.

Il comando **Archivia** scrive un log strutturato con brano, job, esito e autore abbreviato, senza nome del file.

## Strategia di test

### Backend

- `FinanceOperationProviderTest`:
  - finestra e soglia sui confini;
  - residui solo positivi e parte a zero omessa;
  - deduplicazione per un gestore del tenant con la preparazione attiva;
  - nessuna deduplicazione per il Tesoriere o con la preparazione spenta;
  - `CALENDAR` spento.
- `InventoryOperationProviderTest`: richieste in attesa e completate, severità sulla soglia, descrizione senza dati personali, ruoli non ammessi.
- `CatalogueOperationProviderTest`: job in `ERROR` nella finestra, fuori finestra, archiviati, di brani cancellati; job in coda non contati; archivista ammesso; Tesoriere e Utente esclusi.
- `OperationalDashboardServiceTest`: ordinamento con il nuovo dominio, allowlist dei nuovi percorsi, risultato parziale con `CATALOGUE`.
- `DashboardPropertiesValidationTest`: nuovi valori predefiniti e rifiuti.
- `DashboardSecurityConfigurationTest`: `GET /api/dashboard/operations/tracks` per i soli gestori del catalogo.
- Test del servizio dei brani: **Archivia** su job in `ERROR`, rifiuto sugli altri stati, conflitto, job di un altro brano.
- `FinanceServiceTest`: un evento cancellato con compenso previsto e un movimento collegato non compare nelle posizioni aperte del riepilogo e del riepilogo annuale; il movimento resta nelle entrate e nei saldi; il rendiconto per evento comprende l'evento cancellato con il movimento ed esclude quello senza movimenti.
- `OperationalDashboardIT`: bilancio di 15 query, coerenza dei residui con `FinanceService.economicStatus`, elenchi uguali ai conteggi, due tenant isolati, piani generici aggiornati.

### Frontend

- `operations-widget.component.spec.ts`: nuovi tipi, percorsi ammessi e dominio non disponibile.
- Specifiche di economia, inventario, elenco e dettaglio dei brani: lettura di `attention`, filtro attivo e rimozione, focus sul riquadro, comando **Archivia** con conferma.

### End-to-end

`operational-dashboard.spec.ts` verifica per ogni ruolo che le nuove voci restino nella matrice e che i collegamenti aprano la pagina filtrata. La scomparsa della voce dopo la risoluzione è coperta dai test dei provider e da `OperationalDashboardIT`.

## Criteri di accettazione

1. Le tre voci compaiono soltanto ai ruoli della matrice e con le funzionalità richieste.
2. Ogni voce deriva dal dominio autorevole: nessuna tabella o stato nuovo per la dashboard.
3. I residui economici coincidono con quelli di `FinanceService.economicStatus`.
4. La deduplicazione con `EVENT_FOLLOW_UP_REQUIRED` non nasconde mai un evento da entrambe le righe.
5. La voce sulle cancellazioni non espone dati personali.
6. Un caricamento ritentato con successo o archiviato esce dalla voce al successivo aggiornamento.
7. Ogni collegamento apre una pagina il cui elenco coincide con il conteggio.
8. Il nuovo dominio partecipa al risultato parziale e all'ordinamento.
9. La richiesta completa resta entro 15 query con la preparazione spenta e rispetta gli obiettivi di prestazione.
10. Le soglie sono validate all'avvio.
11. Le posizioni aperte del riepilogo, del riepilogo annuale e del rendiconto annuale escludono gli eventi cancellati, e il rendiconto per evento quelli senza movimenti collegati, senza cambiare movimenti e saldi.
12. I test unitari, di integrazione, di sicurezza e del frontend sono verdi.

## Adozione e compatibilità

- Nessuna migrazione obbligatoria: il comando **Archivia** usa la colonna `deleted` già presente su `upload_job`. Eventuali indici derivano dalla misura.
- Le voci sono governate dal flag esistente `application.dashboard.enabled`.
- Al primo avvio con la dashboard attiva compaiono anche i caricamenti non riusciti degli ultimi 30 giorni e tutte le richieste di cancellazione già in attesa. Prima dell'attivazione conviene contarli in staging.
- I client che non conoscono il dominio `CATALOGUE` lo ricevono solo dopo l'aggiornamento del frontend, che va rilasciato insieme al backend.
- Nei tenant con eventi cancellati i totali «da incassare» e «da pagare» del riepilogo e del riepilogo annuale possono diminuire, anche per gli esercizi passati, e il rendiconto per evento perde gli eventi cancellati senza movimenti. I rendiconti esportati prima del rilascio non coincidono più con quelli generati dopo: conviene avvisare i tesorieri.
- Alla consegna, la specifica di base collega questa nelle evoluzioni compatibili e aggiorna il proprio bilancio di query. La [specifica della gestione economica](financial-management-spec.md) indica che le posizioni evento escludono gli eventi cancellati e che il rendiconto per evento esclude quelli senza movimenti collegati.

## Voce esclusa: media in errore

La voce sui media non è inclusa perché oggi non indicherebbe lavoro reale:

- `FAILED` non è mai assegnato, quindi il conteggio sarebbe sempre zero;
- `MIGRATION_PENDING` non richiede un intervento: il file viene verificato alla prima lettura;
- `INVALID`, l'esito di una verifica di integrità fallita, è l'unico stato che richiede un intervento, ma non esiste una pagina che elenchi i media per stato e risalga alla risorsa che li usa: parti di un brano, fotografie dell'inventario, allegati economici, fogli di affidamento.

Una voce `MEDIA_INVALID` potrà essere progettata quando esisterà una pagina di destinazione, per esempio limitata agli spartiti e aperta ai gestori del catalogo.

## Decisioni

Prese il 2026-11-20.

| Aspetto | Decisione |
| --- | --- |
| Soglia delle cancellazioni | 21 giorni: la voce diventa `DANGER` almeno una settimana prima della scadenza del mese (vedi [Inventario](#inventario-inventory_erasures_pending)) |
| Finestra degli eventi da saldare | 365 giorni, mobile; i residui più vecchi restano nella scheda Eventi (vedi [Economia degli eventi](#economia-degli-eventi-finance_events_open)) |
| Eventi cancellati nella gestione economica | Esclusi dalle posizioni aperte di riepilogo, riepilogo annuale e rendiconto annuale (vedi [Posizioni aperte della gestione economica](#posizioni-aperte-della-gestione-economica)) |
| Eventi cancellati nel rendiconto per evento | Esclusi solo quelli senza movimenti collegati; restano quelli con movimenti, che hanno un valore di rendicontazione |

## Requisiti aperti

Nessuno.
