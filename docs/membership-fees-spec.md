# Quote associative annuali

Per ogni esercizio permette di definire la quota associativa con le sue tariffe e la scadenza, di vedere la posizione di ciascun socio e di registrare i pagamenti come movimenti della [Gestione economica](financial-management-spec.md) collegati al socio.

## Stato del documento

ID catalogo: `membership-fees`.
Lo stato corrente è pubblicato nel [Catalogo funzionalità](features.md).

## Contesto

Oggi la quota si registra come un'entrata qualunque, nella categoria di sistema «Quote associative». Il nome del socio va nel testo libero della controparte. Taurus non sa:

- quanto deve ciascun socio;
- chi ha pagato e chi no;
- quali movimenti pagano quale quota.

Il tesoriere tiene quindi un foglio a parte.

Nel codice attuale:

- `financial_movement` non ha un collegamento al socio. `counterparty` è testo libero (`VARCHAR(500)`), senza suggerimenti nell'interfaccia;
- i [compensi ai presenti](event-payout-shares-spec.md) collegano importi e soci tramite `event_payout_settlement` (`user_id`, `movement_id`). Il movimento nasce da `FinanceService.createPayoutMovement`. Finché esiste la liquidazione, importo e direzione del movimento sono bloccati (`finance.movement.payoutSettlement`); l'eliminazione del movimento rilascia la liquidazione;
- la categoria «Quote associative» ha `system_defined = TRUE`, ma il flag non ha effetti: si può rinominare e archiviare;
- `app_user` ha `active`, ma non date di ingresso o uscita. Queste esistono solo in `public.tenant_user_membership` (`joined_at`, `left_at`);
- la cancellazione GDPR anonimizza `app_user` senza eliminarlo, ma non tocca la gestione economica: la controparte dei movimenti conserva il nome.

## Obiettivo

1. Definire per esercizio una quota con una o più tariffe e una scadenza.
2. Generare la posizione di ogni socio tenuto al pagamento, con tariffa, importo dovuto ed eventuale esenzione.
3. Registrare un pagamento creando il movimento e collegandolo a una o più posizioni, oppure collegare un movimento già registrato.
4. Mostrare lo stato derivato delle posizioni, una voce nella dashboard operativa e un'esportazione.
5. Far vedere a ogni socio soltanto la propria posizione.

## Fuori scope

- Ricevute, attestazioni di pagamento e aspetti fiscali. Come per i compensi, restano fuori dal perimetro di Taurus: se servono ricevute, il tenant si rivolge a un consulente.
- Pagamenti online o collegamento a servizi di pagamento.
- Calcolo automatico di riduzioni per età, famiglia o ingresso in corso d'anno: il tesoriere sceglie la tariffa o corregge l'importo.
- Rate programmate. Un pagamento parziale è ammesso, ma non c'è un piano di rate.
- Promemoria automatici pianificati.
- Libro soci, numero di tessera, date di ammissione e recesso.

## Principi

- **La gestione economica resta autorevole.** Un pagamento è un normale movimento d'entrata. Saldi, rendiconti, riporti ed esportazioni lo trattano come oggi.
- **Lo stato si calcola.** Pagato, parziale o insoluto derivano dagli importi collegati, come lo stato economico degli eventi. Non si salvano.
- **Regole flessibili, non rigide.** Le tariffe sono libere: ordinaria, ridotta, familiare, giovani. L'importo di una posizione si può correggere a mano e l'esenzione è esplicita. Taurus non codifica le regole statutarie.

## Decisioni

| Aspetto | Decisione |
| --- | --- |
| Attivazione | Nuova funzionalità tenant `MEMBERSHIP_FEES`, che dipende da `FINANCE` |
| Gestione | Super Admin, Admin, Direttivo e Tesoriere: il gruppo `RoleGroups.financeManagers`, come la gestione economica |
| Consultazione personale | Ogni utente vede soltanto le proprie posizioni |
| Piano | Uno per esercizio |
| Soci tenuti | Utenti attivi e non eliminati, esclusi gli utenti esterni (`ROLE_USER_EXTERNAL`); le aggiunte e le esclusioni sono manuali |
| Pagamento | Un movimento `INCOME` ordinario, ripartito su una o più posizioni con importi che sommano esattamente l'importo del movimento |
| Categoria | Scelta sul piano, con direzione `INCOME` o `BOTH`; proposta la categoria di sistema «Quote associative», se attiva |
| Movimento collegato | Importo e direzione bloccati finché esiste il collegamento; l'eliminazione del movimento rilascia i collegamenti |
| Ripetizione del pagamento | Il `requestKey` del comando si salva in `financial_movement.request_key`, come per le liquidazioni dei compensi |
| Cancellazione GDPR | Controparte dei movimenti collegati sostituita con «Utente eliminato» e note delle posizioni svuotate; importi e saldi invariati |
| Promemoria | Comando manuale per le posizioni insolute |
| Dashboard | Voce per le posizioni scadute e non pagate |

Sono confermate l'esclusione predefinita degli utenti esterni, la gestione delle quote da parte del Direttivo e la sostituzione della controparte alla cancellazione GDPR. La conservazione delle scritture contabili resta a carico del tenant, come indica la sezione sulla [cancellazione GDPR](#cancellazione-gdpr-e-conservazione).

## Autorizzazioni e tenant

| Operazione | Super Admin | Admin | Direttivo | Tesoriere | Archivista | Utente | Utente esterno |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Creare e modificare piani e tariffe | sì | sì | sì | sì | no | no | no |
| Generare e modificare posizioni | sì | sì | sì | sì | no | no | no |
| Registrare e collegare pagamenti | sì | sì | sì | sì | no | no | no |
| Inviare promemoria ed esportare | sì | sì | sì | sì | no | no | no |
| Vedere la propria posizione | sì | sì | sì | sì | sì | sì | no |

Le API di gestione stanno sotto `/api/finance/membership-fees/**`, già protetto per `financeManagers`, con `@RequiresTenantFeature(MEMBERSHIP_FEES)`. La consultazione personale usa `GET /api/users/me/membership-fees`, che verifica la funzionalità e restituisce solo le posizioni dell'utente autenticato. Ogni query lavora nello schema del tenant attivo.

## Modello dati

Migrazione tenant `yyyyMMddHHmmss_membership_fees.xml`, inclusa in `tenant-master.xml`. Migrazione pubblica `yyyyMMddHHmmss_tenant_membership_fees_flag.xml` con la colonna `public.tenant.membership_fees_enabled`, predefinita `false`.

Tutti gli importi sono `NUMERIC(19,4)` e `BigDecimal`.

### `membership_fee_plan`

| Campo | Regola |
| --- | --- |
| campi di audit, `entity_version` | `TenantAuditedEntity` |
| `accounting_year_id` | FK verso `accounting_year`; esercizio creato se assente, con `ensureYear` |
| `name` | obbligatorio, massimo 255 caratteri, per esempio «Quota associativa 2027» |
| `description` | facoltativa |
| `due_date` | scadenza del pagamento, obbligatoria |
| `category_id` | FK verso `financial_category`, direzione `INCOME` o `BOTH` |
| `currency` | `EUR`, come i conti nella prima versione |

Indice unico parziale su `accounting_year_id` per i piani non eliminati.

### `membership_fee_rate`

| Campo | Regola |
| --- | --- |
| `plan_id` | FK in cascata |
| `name` | obbligatorio, univoco nel piano senza distinzione tra maiuscole e minuscole |
| `amount` | maggiore o uguale a zero |
| `default_rate` | una sola tariffa predefinita per piano |
| `display_order` | intero |

Ogni piano ha almeno una tariffa. Una tariffa usata da posizioni non si elimina; si può rinominare.

### `membership_fee_position`

| Campo | Regola |
| --- | --- |
| campi di audit, `entity_version` | `TenantAuditedEntity` |
| `plan_id` | FK |
| `user_id` | FK verso `app_user` con `ON DELETE RESTRICT` |
| `rate_id` | FK verso la tariffa |
| `amount_due` | copiato dalla tariffa alla creazione o al cambio di tariffa; correggibile |
| `amount_overridden` | vero se l'importo è stato corretto a mano |
| `exempt` | vero: dovuto zero |
| `notes` | facoltative, massimo 1000 caratteri; mai nelle notifiche |

Indice unico parziale su `(plan_id, user_id)` per le posizioni non eliminate. Cambiare la tariffa di un piano non cambia le posizioni esistenti: il comando **Applica tariffa** le aggiorna in modo esplicito.

### `membership_fee_payment`

| Campo | Regola |
| --- | --- |
| `position_id` | FK verso la posizione |
| `movement_id` | FK verso `financial_movement` |
| `amount` | maggiore di zero |
| campi di audit | eliminazione logica |

La somma dei collegamenti attivi di un movimento è uguale al suo importo. Un movimento collegato a quote non può essere anche una liquidazione di compensi.

### Stato derivato

```text
dovuto = 0 se esente, altrimenti amount_due
versato = somma dei collegamenti attivi della posizione
residuo = dovuto - versato
```

| Stato | Regola, valutata in quest'ordine |
| --- | --- |
| `EXEMPT` | esente e nessun versamento |
| `OVERPAID` | residuo negativo |
| `PAID` | residuo zero |
| `PARTIALLY_PAID` | versato maggiore di zero |
| `UNPAID` | nessun versamento |

Una posizione `PARTIALLY_PAID` o `UNPAID` è **scaduta** dopo `due_date`. Lo stato non si salva.

## Regole

### Piano e posizioni

- Creare un piano non crea posizioni. Il comando **Genera posizioni** le crea per i soci tenuti che non ne hanno una, con la tariffa predefinita. Si può ripetere: crea solo quelle mancanti, per esempio per i soci entrati dopo.
- Una posizione si aggiunge anche per un singolo utente, compresi gli utenti esterni e i non attivi.
- Una posizione senza pagamenti si elimina logicamente. Con pagamenti va prima scollegato ogni pagamento (`409 finance.feePosition.locked`).
- Un piano si elimina solo se nessuna posizione ha pagamenti (`409 finance.feePlan.locked`).
- Un socio disattivato o rimosso dal tenant conserva le posizioni: compare come «non attivo».

### Registrazione di un pagamento

Il dialogo **Registra pagamento** parte da una posizione e permette di aggiungerne altre, per esempio i familiari. Chiede conto, data, importo per posizione, descrizione e documento facoltativo. In una sola transazione:

1. crea un movimento `INCOME` ordinario con la logica di `FinanceService`, senza la notifica del movimento:
   - categoria del piano;
   - importo uguale alla somma degli importi per posizione;
   - controparte con il nome del primo socio;
   - descrizione proposta «Quota associativa 2027 · Nome Cognome»;
2. crea i collegamenti;
3. ricalcola le aperture degli esercizi successivi, come ogni movimento.

Si applicano tutte le regole del movimento: conto e categoria attivi, data nell'esercizio, importo positivo. Il `requestKey` del comando, salvato in `financial_movement.request_key` come per le liquidazioni dei compensi, rende la ripetizione idempotente: una richiesta già elaborata restituisce il movimento creato e i suoi collegamenti, senza nuove scritture.

### Collegamento di un movimento esistente

**Collega movimento** cerca tra i movimenti `INCOME` ordinari non eliminati e senza collegamenti, filtrando per periodo, importo e controparte, e li ripartisce sulle posizioni con la stessa regola della somma esatta.

Ripetere il collegamento di un movimento con le stesse posizioni e gli stessi importi restituisce i collegamenti esistenti. Una ripartizione diversa risponde `409 finance.feePayment.exists`.

**Scollega** elimina logicamente i collegamenti di un movimento, che resta nella gestione economica come entrata qualunque.

### Correzioni del movimento

Finché esistono collegamenti attivi:

- importo e direzione del movimento non cambiano (`409 finance.movement.feePayment`); per correggerli si scollega, si corregge e si ricollega;
- conto, data, categoria, descrizione e controparte restano modificabili;
- l'eliminazione del movimento elimina logicamente i suoi collegamenti, come avviene per le liquidazioni dei compensi.

## Notifiche

Seguono lo [stile editoriale delle notifiche](notification-editorial-style.md). Le operazioni di gestione usano sorgente `FINANCE` e i destinatari delle notifiche economiche. Le notifiche personali usano sorgente `FINANCE`, aggregato `MEMBERSHIP_FEE`, e sono soggette a `NotificationFeaturePolicy`.

| Evento | Destinatari | Titolo | Descrizione |
| --- | --- | --- | --- |
| piano creato o modificato | gestione economica | `Economia: piano delle quote aggiornato` | «“Nome Cognome” ha aggiornato il piano “Quota associativa 2027”.» |
| posizioni generate | gestione economica | `Economia: posizioni delle quote generate` | «Sono state create 42 posizioni per “Quota associativa 2027”.» |
| pagamento registrato o collegato | gestione economica | `Economia: quota registrata` | «“Nome Cognome” ha registrato un pagamento di 30,00 € per 2 posizioni.» |
| pagamento registrato o collegato | socio | `Quote: pagamento registrato` | «È stato registrato un pagamento per la quota 2027.» |
| promemoria | socio | `Quote: quota da versare` | «La quota 2027 scade il 31/03/2027.» oppure «La quota 2027 è scaduta il 31/03/2027.» |
| promemoria inviati | gestione economica | `Economia: promemoria delle quote inviati` | «Promemoria inviato a 12 soci.» |

Un pagamento produce una sola notifica di gestione, non una per posizione né una per il movimento. La notifica personale non indica importi: il socio li vede nella propria pagina.

Il promemoria ha una chiave per piano, socio e giorno: ripetuto nello stesso giorno non genera doppioni. Con la notifica personale, le preferenze di notifica devono mostrare la categoria economica anche agli utenti senza ruoli economici, quando `MEMBERSHIP_FEES` è attiva.

## Dashboard operativa

Nuova voce `MEMBERSHIP_FEES_OVERDUE` del dominio `FINANCE`, per la gestione economica con `MEMBERSHIP_FEES` attiva:

- conteggio delle posizioni scadute dei piani non eliminati;
- severità `WARNING`;
- percorso `/finance?tab=fees&attention=overdue`.

Il provider aggiunge una query aggregata al limite della dashboard, che la specifica delle [nuove voci](operational-dashboard-extensions-spec.md) porta a 15.

## Esportazione

`GET /api/finance/membership-fees/plans/{id}/report?format=csv|xlsx` produce l'elenco delle posizioni. Per ogni socio riporta nome, tariffa, dovuto, versato, residuo, stato, indicazione di scadenza superata, scadenza, movimenti collegati con data, conto e importo, e note.

L'esportazione segue `FinanceReportService`:

- intestazione con tenant, piano, data e autore;
- notifica `REPORT_EXPORTED`;
- `Cache-Control: no-store`.

Le celle di testo sono neutralizzate contro la formula injection, perché contengono nomi e note.

## API

Sotto `/api/finance/membership-fees`:

| Metodo | Percorso | Uso |
| --- | --- | --- |
| `GET` | `/plans` | piani con totali: dovuto, versato, posizioni per stato |
| `POST` | `/plans` | crea il piano con le tariffe |
| `PUT` | `/plans/{id}` | modifica, con `version` |
| `DELETE` | `/plans/{id}` | elimina, se senza pagamenti |
| `POST` | `/plans/{id}/positions/generate` | crea le posizioni mancanti; risponde con il numero di posizioni create |
| `GET` | `/plans/{id}/positions` | elenco paginato con filtri per stato, scadute, tariffa e testo |
| `GET` | `/plans/{id}/members` | utenti senza posizione nel piano, esterni e non attivi compresi, per **Aggiungi socio** |
| `POST` | `/plans/{id}/positions` | aggiunge un utente |
| `PATCH` | `/positions/{id}` | tariffa, importo, esenzione, note, con `version` |
| `POST` | `/plans/{id}/positions/rate` | applica una tariffa alle posizioni scelte |
| `DELETE` | `/positions/{id}` | elimina, se senza pagamenti |
| `POST` | `/payments` | registra movimento e collegamenti |
| `POST` | `/payments/link` | collega un movimento esistente |
| `GET` | `/payments/movements/{movementId}` | posizioni pagate dal movimento, per il riquadro **Quote** del dettaglio |
| `DELETE` | `/payments/movements/{movementId}` | scollega tutti i collegamenti del movimento |
| `GET` | `/payments/candidates` | movimenti collegabili |
| `POST` | `/plans/{id}/reminders` | promemoria alle posizioni insolute, o a quelle scelte |
| `GET` | `/plans/{id}/report` | esportazione |

`GET /api/users/me/membership-fees` restituisce le posizioni dell'utente: piano, scadenza, tariffa, dovuto, versato, stato e date dei pagamenti, senza conti né note.

Corpo di `POST /payments`:

```json
{
  "requestKey": "6f1c…",
  "accountId": 3,
  "bookingDate": "2027-02-14",
  "description": "Quota associativa 2027 · Anna Rossi",
  "documentReference": null,
  "allocations": [
    { "positionId": 18, "amount": 30.00 },
    { "positionId": 19, "amount": 15.00 }
  ]
}
```

### Errori

| Stato | Chiave | Caso |
| --- | --- | --- |
| `400` | `finance.feePlan.invalid` | nome, scadenza o categoria mancanti o non validi |
| `400` | `finance.feeRate.required` | nessuna tariffa, o nessuna predefinita |
| `400` | `finance.feeRate.invalid` | importo negativo o nome mancante |
| `400` | `finance.feePayment.invalid` | nessuna posizione, importi non positivi, posizioni di piani diversi |
| `404` | `finance.feePlan.notFound` | piano inesistente |
| `404` | `finance.feePosition.notFound` | posizione inesistente |
| `404` | `finance.feePosition.userNotFound` | posizione aggiunta per un utente inesistente |
| `409` | `finance.feePlan.yearExists` | piano già presente per l'esercizio |
| `409` | `finance.feePlan.locked` | eliminazione con pagamenti |
| `409` | `finance.feePlan.versionConflict` | modifica concorrente |
| `409` | `finance.feeRate.nameExists` | tariffa con lo stesso nome |
| `409` | `finance.feeRate.inUse` | eliminazione di una tariffa usata da posizioni |
| `409` | `finance.feePosition.exists` | utente con una posizione nel piano |
| `409` | `finance.feePosition.locked` | eliminazione o cambio di piano con pagamenti |
| `409` | `finance.feePosition.versionConflict` | modifica concorrente |
| `409` | `finance.feePayment.exists` | movimento già collegato o liquidazione di compensi |
| `409` | `finance.movement.feePayment` | modifica di importo o direzione di un movimento collegato |
| `422` | `finance.feePayment.amountMismatch` | somma dei collegamenti diversa dall'importo del movimento |
| `422` | `finance.feePayment.directionInvalid` | movimento non `INCOME` o non ordinario |
| `422` | `finance.feePlan.categoryDirection` | categoria di sola uscita |

Si riusano `finance.account.archived`, `finance.category.archived` e le altre regole del movimento.

## Interfaccia

### Gestione economica

Nuova scheda **Quote** dopo **Compensi**, visibile con `MEMBERSHIP_FEES` e caricata in differita come la scheda dei compensi. Se la funzionalità viene spenta, la pagina torna ai movimenti.

La scheda, una volta aperta, resta in memoria. Ogni volta che si torna su **Quote** da un'altra scheda di Economia, piano e posizioni si rileggono dal backend, mentre esercizio, filtri e selezione restano quelli di prima. Così un movimento eliminato o modificato nella scheda **Movimenti** si vede subito nelle posizioni, senza ricaricare la pagina: l'eliminazione rilascia i collegamenti e la posizione torna dovuta.

- Selettore dell'esercizio. Senza piano, la scheda propone **Crea piano** con le tariffe.
- Riepilogo: dovuto, versato, residuo, posizioni per stato, scadute.
- Tabella delle posizioni: socio, tariffa, dovuto, versato, stato, scadenza. Filtri, selezione multipla per **Applica tariffa** e **Invia promemoria**, azioni per riga **Registra pagamento**, **Modifica**, **Collega movimento**.
- Nei dialoghi **Registra pagamento** e **Collega movimento**, gli importi vuoti hanno come segnaposto la prima tariffa del piano con un importo positivo, nell'ordine delle tariffe, oppure 10,00 € se il piano non ne ha. Il segnaposto vale per gli importi delle posizioni e per il filtro dell'importo.
- Nel dettaglio di un movimento collegato, il riquadro **Quote** indica le posizioni pagate e permette di scollegarle.
- Stati in italiano: «Esente», «Versata in eccesso», «Versata», «Parziale», «Da versare», con «Scaduta» come indicazione aggiuntiva.

### Profilo personale

Il riquadro **Le mie quote** elenca le posizioni dell'utente per esercizio, con stato, scadenza e date dei pagamenti. Senza posizioni, il riquadro non compare.

## Cancellazione GDPR e conservazione

- La cancellazione GDPR mantiene le posizioni e i collegamenti, perché `app_user` resta anonimizzato e gli importi non cambiano.
- La controparte dei movimenti collegati alle posizioni del socio viene sostituita con «Utente eliminato». Il collegamento rende la sostituzione precisa: senza di esso non si saprebbe quali movimenti contengono il nome.
- La descrizione proposta per un pagamento registrato, «<piano> · <socio>», contiene il nome: dove compare, il nome del socio diventa «Utente eliminato». La sostituzione avviene prima dell'anonimizzazione di `app_user`, quando il nome è ancora noto.
- Le note delle posizioni del socio vengono svuotate, comprese quelle delle posizioni eliminate.
- La conservazione di registri e documenti contabili resta responsabilità del tenant, come per il resto della gestione economica.

## Osservabilità

- `taurus.membership_fees.payments` per esito: registrato, collegato, ripetuto;
- `taurus.membership_fees.reminders`;
- log con identificativi di piano, posizione e movimento, mai nomi, importi per socio o note.

## Strategia di test

### Backend

- `MembershipFeeServiceTest`:
  - stati derivati e ordine di valutazione;
  - generazione ripetibile;
  - esclusione degli esterni;
  - somma esatta dei collegamenti;
  - blocco di importo e direzione;
  - rilascio all'eliminazione del movimento;
  - incompatibilità con le liquidazioni dei compensi.
- `MembershipFeeIT`:
  - autorizzazioni per ruolo e consultazione personale;
  - funzionalità e dipendenza da `FINANCE`;
  - isolamento tra tenant;
  - idempotenza del pagamento;
  - saldi e aperture dopo un pagamento in un esercizio passato;
  - promemoria senza doppioni nello stesso giorno;
  - una sola notifica di gestione per pagamento;
  - voce della dashboard;
  - esportazione con neutralizzazione;
  - cancellazione GDPR con controparte sostituita e importi invariati.
- `TenantFeatureServiceTest`: dipendenza di `MEMBERSHIP_FEES` da `FINANCE`.

### Frontend

Spec della scheda, dei dialoghi di piano, pagamento e collegamento, del riquadro personale e del servizio: somma degli importi, etichette italiane, conflitti di versione, chiave del comando conservata tra i tentativi, segnaposto degli importi ricavato dalle tariffe. Lo spec della pagina Economia verifica che la scheda si rilegga solo quando si torna su di essa; quello della scheda verifica che la rilettura conservi esercizio, filtri e selezione e apra il piano dell'anno in corso se quello scelto non c'è più.

## Criteri di accettazione

1. Con `MEMBERSHIP_FEES` attiva, la gestione economica crea un piano per esercizio con tariffe e scadenza.
2. La generazione crea una posizione per ogni socio tenuto e si può ripetere senza doppioni.
3. Un pagamento crea un solo movimento d'entrata, ripartito su una o più posizioni con somma esatta.
4. Saldi, rendiconti e riporti trattano il pagamento come ogni altro movimento.
5. Importo e direzione di un movimento collegato non cambiano finché esiste il collegamento.
6. Lo stato delle posizioni è calcolato e coerente con gli importi collegati, anche nella scheda **Quote** subito dopo l'eliminazione di un movimento collegato, senza ricaricare la pagina.
7. Ogni socio vede soltanto le proprie posizioni.
8. La dashboard conta le posizioni scadute.
9. I promemoria non si duplicano nello stesso giorno.
10. La cancellazione GDPR non cambia importi né saldi e toglie il nome dalle controparti collegate.

## Adozione

- Le migrazioni creano tabelle nuove e una colonna pubblica con valore predefinito `false`.
- I movimenti già registrati nella categoria «Quote associative» non vengono collegati automaticamente: il comando **Collega movimento** li propone.
- La specifica dei [flag per tenant](tenant-feature-flags-spec.md) riceve la nuova funzionalità e la sua dipendenza.
- Rollback: la versione precedente ignora le tabelle. I movimenti restano validi; i collegamenti si perdono solo se le tabelle vengono eliminate, cosa da non fare senza esportarle.

## Piano di sviluppo

Lo sviluppo procede in sei fasi. Ogni fase si chiude su un ramo verificato e unibile da solo. La funzionalità resta spenta per impostazione predefinita (`membership_fees_enabled = false`), quindi le fasi intermedie non cambiano nulla per i tenant.

La specifica è approvata e non ha requisiti aperti: lo sviluppo può partire dalla fase 1.

| Fase | Contenuto | Moduli | Dipende da | Dimensione |
| ---: | --- | --- | --- | --- |
| 1 | Funzionalità tenant e modello dati | BE, FE | — | piccola |
| 2 | Piani, tariffe e posizioni | BE | 1 | media |
| 3 | Pagamenti e collegamenti ai movimenti | BE | 2 | media |
| 4 | Scheda **Quote** della gestione economica | FE | 3 | media |
| 5 | Pagina personale, promemoria, dashboard ed esportazione | BE, FE | 4 | media |
| 6 | Cancellazione GDPR e chiusura | BE, documentazione | 3 | piccola |

La fase 5 segue la 4 perché entrambe modificano la pagina della gestione economica. La fase 6 può procedere in parallelo alle fasi 4 e 5, ma la chiusura del catalogo arriva per ultima.

### Fase 1: funzionalità tenant e modello dati

- `TenantFeature.MEMBERSHIP_FEES`, con la dipendenza da `FINANCE` accanto a quella di `EVENT_PAYOUTS`.
- Colonna pubblica `tenant.membership_fees_enabled`, mappata in `Tenants`, `TenantsDTO`, `TenantFeaturesDTO` e `TenantsServiceImpl` come `event_payouts_enabled`.
- Migrazione tenant con le quattro tabelle, i vincoli e gli indici unici parziali; entità in `domain/finance` e repository in `repository/finance`.
- Frontend: la nuova funzionalità in `tenant-features.module.ts`, `tenants.module.ts`, nel dettaglio del tenant e in `tenant-feature.service.ts`.
- Aggiornamento della specifica dei [flag per tenant](tenant-feature-flags-spec.md).
- Test: `TenantFeatureServiceTest` per la dipendenza. Le migrazioni girano negli IT che creano gli schemi dei tenant.

### Fase 2: piani, tariffe e posizioni

- `MembershipFeeService` in `service/finance`, sul modello di `PayoutService`: piani con tariffe, posizioni, comando **Applica tariffa** e conflitti di versione.
- L'esercizio si crea con `ensureYear`, oggi privato in `FinanceService`: va reso disponibile senza duplicarlo.
- I soci tenuti seguono la regola già usata dal calendario: è esterno l'utente che ha soltanto il ruolo `ROLE_USER_EXTERNAL`.
- **Genera posizioni** crea soltanto le posizioni mancanti. Due richieste concorrenti si fermano sull'indice unico `(plan_id, user_id)`.
- Lo stato derivato sta in una classe pura, come `PayoutCalculator`; le somme versate si leggono con una sola query aggregata.
- `MembershipFeeResource` sotto `/api/finance/membership-fees`, con `@RequiresTenantFeature(MEMBERSHIP_FEES)`. I ruoli sono già coperti: `/api/finance/**` è riservato a `financeManagers`.
- Notifiche di gestione «piano aggiornato» e «posizioni generate».
- Codici d'errore nel [catalogo](application-errors-standard.md) e messaggi del frontend nello stesso commit: `check-error-catalog.mjs` rifiuta un codice del backend senza messaggio.
- Test: `MembershipFeeServiceTest` per stati, generazione ed esclusione degli esterni.

### Fase 3: pagamenti e collegamenti

- In `FinanceService`:
  - il movimento del pagamento nasce come quello delle liquidazioni (`createPayoutMovement`), senza la notifica del movimento manuale; il metodo va reso generico invece di duplicarlo;
  - il blocco di importo e direzione (`requireSettlementAmount`) e il rilascio all'eliminazione (`releasePayoutSettlements`) valgono anche per i collegamenti delle quote;
  - un movimento con una liquidazione non si collega alle quote, e viceversa.
- Registrazione, collegamento, scollegamento e movimenti collegabili in `MembershipFeeService`, con il ricalcolo delle aperture degli esercizi successivi.
- La ripetizione del comando segue `PayoutService`: il `requestKey` si salva in `financial_movement.request_key` e una richiesta ripetuta restituisce il movimento già creato con i suoi collegamenti. Un collegamento ripetuto con la stessa ripartizione restituisce i collegamenti esistenti.
- Notifiche: una di gestione per pagamento e una personale al socio (`NotificationAudience.user`, aggregato `MEMBERSHIP_FEE`). `NotificationFeaturePolicy` lega l'aggregato a `MEMBERSHIP_FEES`.
- Metrica `taurus.membership_fees.payments`.
- Test: somma esatta, blocco e rilascio del movimento, incompatibilità con le liquidazioni, in `MembershipFeeServiceTest` e `FinanceServiceTest`.

### Fase 4: scheda Quote

- Scheda **Quote** dopo **Compensi** in `finance.component`, aperta in differita come quella dei compensi. Se la funzionalità si spegne, la pagina torna ai movimenti.
- Componente `components/finance-membership-fees`, sul modello di `finance-payouts`: selettore dell'esercizio, riepilogo, tabella delle posizioni con filtri e selezione multipla, dialoghi del piano, del pagamento, del collegamento e della posizione.
- Il dialogo del pagamento conserva il `requestKey` tra i tentativi.
- Riquadro **Quote** nel dettaglio di un movimento collegato, con **Scollega**.
- Servizio `membership-fees.service.ts`.
- Passo della guida `page.finance.fees`, con `requires: [MEMBERSHIP_FEES]`, e nuova revisione del catalogo della guida.
- Per i componenti PrimeNG si consulta `docs/llms-full.md`.

### Fase 5: pagina personale, promemoria, dashboard ed esportazione

- `GET /api/users/me/membership-fees`, con un matcher dedicato in `SecurityConfiguration` come per `/api/users/me/calendar-events`, e riquadro **Le mie quote** nel profilo.
- Promemoria con chiave deterministica (`NotificationEventKey.deterministic`) per piano, socio e giorno, e metrica `taurus.membership_fees.reminders`.
- Le preferenze di notifica non richiedono modifiche: il profilo mostra già tutte le categorie, compresa «Economia».
- Voce `MEMBERSHIP_FEES_OVERDUE` in `FinanceOperationProvider`, con:
  - il percorso in `TARGET_PATHS` di `OperationalDashboardService`;
  - il filtro `attention=overdue` nella scheda **Quote**;
  - il percorso ammesso nel widget della dashboard.
- Esportazione CSV e XLSX. La neutralizzazione delle formule di `OnboardingReportService.safe` va estratta in un componente condiviso, perché `FinanceReportService` non ne ha una.

### Fase 6: cancellazione GDPR e chiusura

- In `DataErasureService.eraseUserDataInCurrentTenant`: note delle posizioni svuotate e controparte «Utente eliminato» sui movimenti collegati alle posizioni del socio.
- `MembershipFeeIT` con gli scenari della [strategia di test](#strategia-di-test), spec del frontend e voce nel [runbook dei test](runbook-test.md).
- Rimandi nella [gestione economica](financial-management-spec.md) e nella [dashboard operativa](operational-dashboard-spec.md).
- Catalogo: stato `implemented`, prove e soglie di copertura aggiornate.
- Verifiche: `./mvnw verify -Dtaurus.test.requireDocker=true`, `npm run test:coverage`, `npm run build` e i validatori del catalogo.

### Punti di attenzione

- **Dashboard al limite.** Prima delle quote la misura contava 14 query con la preparazione spenta. Con la voce delle quote `OperationalDashboardIT` ne conta 15, il limite attuale (misura del 2026-11-22). Con la voce dell'organico delle [convocazioni nominali](event-convocations-spec.md#decisioni) si arriva a 16, il nuovo limite deciso in quella specifica.
- **Categoria di sistema.** «Quote associative» si può rinominare e archiviare, perché `system_defined` non ha effetti. Il piano salva la categoria scelta; la proposta vale solo se la categoria è attiva.
- **Esercizi passati.** Un pagamento datato in un esercizio precedente ricalcola le aperture successive: `MembershipFeeIT` lo verifica come per i movimenti.

## Decisioni rinviate

- Promemoria automatici prima e dopo la scadenza.
- Proposta automatica della tariffa da regole: età, ingresso in corso d'anno, nucleo familiare.
- Collegamento ai soci anche per le altre entrate, per esempio le donazioni.
- Sostituzione del nome nelle controparti dei compensi liquidati, che oggi la cancellazione GDPR non tocca.

## Requisiti aperti

Nessuno: le decisioni sono raccolte nella sezione [Decisioni](#decisioni).
