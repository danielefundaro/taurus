# Nuove funzionalità proposte

Ricognizione del 2026-11-19 sulle funzionalità che si possono sviluppare a partire da quanto già realizzato.

La base è il [Catalogo funzionalità](../features.md): 39 voci, di cui 36 `implemented` e 3 `in-progress` (editor di scrittura musicale, runbook operativo, runbook di test). Le voci in corso non compaiono qui: hanno già una specifica e un piano.

Le proposte vengono dalle sezioni «Fuori ambito», «Fuori scope», «Decisioni rinviate» ed «Evoluzioni successive» delle specifiche. Per ciascuna è stato controllato nel codice che non esista già. Due proposte, le [statistiche delle presenze](#7-statistiche-delle-presenze-per-socio-e-per-sezione) e le [quote associative](#10-quote-associative-annuali), non vengono dalle specifiche: sono indicate come «proposta».

## Criteri

- **Ordine.** Dal lavoro più semplice al più impegnativo, stimato su ampiezza, moduli toccati, migrazioni e verifiche manuali necessarie.
- **Difficoltà.** È una stima, non una misura: bassa (pochi giorni), media (da una a tre settimane), alta (più settimane), molto alta (mesi o lavoro su tutti i moduli).
- **Voto.** Da 1 a 10, misura la convenienza: utilità per le associazioni, rapporto con lo sforzo, quanto riusa ciò che esiste e quanto rischio introduce.
- **Vincoli di progetto.** Ogni proposta rispetta il costo zero per le associazioni (nessun servizio esterno a pagamento) e l'isolamento tra tenant.

## Quadro d'insieme

| # | Funzionalità | Origine | Moduli | Difficoltà | Voto |
| ---: | --- | --- | --- | --- | ---: |
| 1 | [Nuove voci nella dashboard operativa](#1-nuove-voci-nella-dashboard-operativa) | `operational-dashboard` | BE, FE | Bassa | 8 |
| 2 | [Lista «Primi passi» per i tenant nuovi](#2-lista-primi-passi-per-i-tenant-nuovi) | `guided-tour`, `tenant-onboarding-import` | BE, FE | Bassa | 7 |
| 3 | [Gestione dei dispositivi push](#3-gestione-dei-dispositivi-push) | `notification-preferences` | BE, FE | Bassa | 6 |
| 4 | [Feed con i soli eventi per cui si è disponibili](#4-feed-con-i-soli-eventi-per-cui-si-è-disponibili) | `external-calendar-feed` | BE, FE | Bassa | 6 |
| 5 | [Formati di fogli adesivi commerciali](#5-formati-di-fogli-adesivi-commerciali) | `inventory-qr-code` | BE, FE | Bassa | 5 |
| 6 | [Copia della preparazione e modelli riutilizzabili](#6-copia-della-preparazione-e-modelli-riutilizzabili) | `event-preparation` | BE, FE | Media | 8 |
| 7 | [Statistiche delle presenze](#7-statistiche-delle-presenze-per-socio-e-per-sezione) | proposta | BE, FE | Media | 7 |
| 8 | [Canale e-mail per le notifiche](#8-canale-e-mail-per-le-notifiche) | `notification-preferences` | BE, FE | Media | 7 |
| 9 | [Esportazione completa del tenant](#9-esportazione-completa-del-tenant) | `tenant-onboarding-import` | BE, FE | Media | 7 |
| 10 | [Quote associative annuali](#10-quote-associative-annuali) | proposta | BE, FE | Media | 7 |
| 11 | [Scanner QR nell'applicazione](#11-scanner-qr-nellapplicazione) | `inventory-qr-code` | FE | Media | 6 |
| 12 | [Importazione di movimenti e assegnazioni](#12-importazione-di-movimenti-economici-e-assegnazioni-dellinventario) | `tenant-onboarding-import` | BE, FE | Media | 6 |
| 13 | [Convocazioni nominali e organico per parte](#13-convocazioni-nominali-e-organico-per-parte) | `event-preparation`, `operational-dashboard` | BE, FE | Alta | 8 |
| 14 | [Annotazioni personali sulle parti](#14-annotazioni-personali-sulle-parti) | `score-preview-printing` | BE, FE | Alta | 6 |
| 15 | [Consultazione offline di programma e parti](#15-consultazione-offline-di-programma-e-parti) | `event-preparation`, `inventory-qr-code` | FE, BE | Alta | 6 |
| 16 | [Gestione delle manutenzioni dell'inventario](#16-gestione-delle-manutenzioni-dellinventario) | `inventory-qr-code` | BE, FE | Alta | 5 |
| 17 | [Pacchetto ZIP o PDF dell'evento](#17-pacchetto-zip-o-pdf-dellevento) | `event-preparation` | BE, FE | Alta | 4 |
| 18 | [Aggiornamento dei dati importati con confronto](#18-aggiornamento-dei-dati-importati-con-confronto-campo-per-campo) | `tenant-onboarding-import` | BE, FE, Keycloak | Alta | 4 |
| 19 | [Altre lingue](#19-altre-lingue) | `guided-tour` | BE, FE, Keycloak, Info | Molto alta | 3 |
| 20 | [Sincronizzazione bidirezionale dei calendari](#20-sincronizzazione-bidirezionale-dei-calendari) | `external-calendar-feed`, `recurring-calendar-events` | BE, FE | Molto alta | 2 |

## 1. Nuove voci nella dashboard operativa

[Dashboard operativa trasversale](../operational-dashboard-spec.md#evoluzioni-successive-compatibili) — difficoltà bassa — **voto 8/10**.

La specifica elenca già le righe da aggiungere senza cambiare il contratto della dashboard:

- eventi con importi ancora da incassare o da pagare;
- richieste di cancellazione dei dati da lavorare;
- media in stato `FAILED` o `MIGRATION_PENDING`;
- caricamenti di spartiti bloccati.

La specifica cita anche le preferenze personali per nascondere i gruppi solo informativi, che possono seguire in un secondo momento.

**Cosa esiste già**

- `OperationalDashboardService` con un provider per dominio (per esempio `InventoryOperationProvider`) e i percorsi consentiti per ogni tipo.
- `DashboardOperationType` con 15 tipi, nessuno dei quali copre le voci sopra.
- Lo stato economico calcolato dell'evento (`FinanceService.economicStatus`), con i residui da incassare e da pagare.
- `MediaAssetStatus` con `FAILED` e `MIGRATION_PENDING`, le richieste `InventoryErasureRequest` con il loro stato e la coda dei caricamenti `QueueUploadFiles`.

**Cosa serve**

- Nuovi tipi nell'enum e le righe nei provider, o nuovi provider per media e spartiti.
- Query di conteggio indicizzate, dentro il bilancio di query misurato dalla specifica.
- Le pagine di destinazione con il filtro `attention` corrispondente. Per i media falliti la pagina va individuata o creata.
- Test di autorizzazione per ruolo e del numero di query, aggiornamento della specifica e della guida.

**Pro**

- Nessuna tabella nuova: la specifica impone di derivare ogni riga dal dominio autorevole, e il modello è già predisposto.
- Fa emergere lavoro oggi invisibile: un media fallito o un caricamento bloccato non avvisa nessuno.
- Il Tesoriere non vede la preparazione degli eventi: la riga economica gli dà una lista di lavoro propria.

**Contro e rischi**

- Sovrapposizione parziale con `EVENT_FOLLOW_UP_REQUIRED`, che segnala già gli eventi degli ultimi 30 giorni da chiudere quando la preparazione è attiva. Serve una regola di deduplicazione, come quella già adottata per le disponibilità.
- Ogni riga aggiunge query alla richiesta della dashboard, che ha un bilancio fisso.

**Motivazione del voto.** Lavoro piccolo e già progettato, con un beneficio immediato per amministratori e tesorieri.

## 2. Lista «Primi passi» per i tenant nuovi

[Guida introduttiva per ruolo](../guided-tour-spec.md#evoluzioni-successive) e [Onboarding guidato](../tenant-onboarding-import-spec.md#evoluzioni-successive-compatibili) — difficoltà bassa — **voto 7/10**.

Una sezione della dashboard per gli amministratori di un'associazione appena creata, con i passi che la rendono operativa:

- importare strumenti e utenti;
- configurare conti e saldi iniziali;
- attivare le funzionalità utili;
- creare il primo evento;
- invitare i soci.

Ogni passo risulta completato da solo quando il dato esiste.

**Cosa esiste già**

- L'importazione iniziale con le sezioni strumenti, utenti, inventario, categorie, conti e saldi iniziali (`OnboardingSection`).
- La guida per ruolo con lo stato salvato nel backend (`GuidedTourProgress`).
- La dashboard con i provider e le funzionalità per tenant.

**Cosa serve**

- Un provider che ricava lo stato di ogni passo dai dati, con conteggi semplici.
- Un criterio di chiusura (tutti i passi completati, oppure **Nascondi**), che richiede un piccolo stato persistito e quindi una migrazione.
- Passi condizionati alle funzionalità attive del tenant, testi secondo lo [stile editoriale](../notification-editorial-style.md).

**Pro**

- Riduce gli abbandoni nelle prime settimane, il momento in cui un'associazione decide se adottare Taurus.
- Rende visibile l'importazione iniziale, che altrimenti si trova solo nel menu.
- Riusa guida, importazione e dashboard senza toccarne il comportamento.

**Contro e rischi**

- La specifica della dashboard esclude le checklist indipendenti dai dati di dominio: i passi devono derivare dai dati, non essere spunte manuali.
- Rischio di ripetere quanto dice la guida: i due strumenti vanno distinti (la guida spiega, la lista misura).
- Il valore si esaurisce dopo la configurazione iniziale.

**Motivazione del voto.** Effetto alto sull'adozione con poco codice nuovo.

## 3. Gestione dei dispositivi push

[Preferenze notifiche granulari](../notification-preferences-spec.md#evoluzioni-successive) — difficoltà bassa — **voto 6/10**.

Nel profilo, l'elenco dei dispositivi su cui l'utente riceve le notifiche push. Per ognuno: un nome riconoscibile (browser e sistema), la data di registrazione, l'ultima consegna riuscita e il comando per rinominarlo o revocarlo.

**Cosa esiste già**

- `PushSubscription` con endpoint e chiavi.
- Le consegne `NotificationPushDelivery` con tentativi, scadenza ed ultimo errore.
- La pagina profilo con le preferenze delle notifiche.

**Cosa serve**

- Una migrazione su `push_subscription` per etichetta, famiglia di browser e sistema, data dell'ultima consegna e dell'ultimo errore.
- Gli endpoint per elencare, rinominare e revocare i soli dispositivi propri.
- L'aggiornamento della data di consegna quando un invio riesce.
- La rimozione delle sottoscrizioni che il servizio push dichiara scadute, se non è già presente (da verificare).

**Pro**

- L'utente capisce perché un dispositivo non riceve le notifiche, senza chiedere all'amministratore.
- Si revoca un telefono perso o venduto: i push riportano titoli e orari degli eventi.
- Meno consegne verso dispositivi che non esistono più.

**Contro e rischi**

- Lo user agent è un dato personale: va ridotto alla sola famiglia di browser e sistema.
- L'endpoint non va mai esposto per intero al frontend.
- Il valore percepito è modesto finché le notifiche funzionano.

**Motivazione del voto.** Utile e sicuro, ma non cambia il lavoro quotidiano.

## 4. Feed con i soli eventi per cui si è disponibili

[Feed calendario esterno](../external-calendar-feed-spec.md#fuori-ambito) — difficoltà bassa — **voto 6/10**.

Un'opzione del feed ICS personale che include solo gli eventi per cui l'utente ha risposto «disponibile», oppure che esclude quelli con «non disponibile».

**Cosa esiste già**

- Il feed personale con i livelli `MINIMAL` e `STANDARD`, `calendar_uid` e `calendar_sequence`.
- Le tombstone per gli eventi rimossi (`CalendarEventFeedTombstone`).
- Le disponibilità `AVAILABLE` e `UNAVAILABLE` per evento e utente.

**Cosa serve**

- Un nuovo attributo della sottoscrizione con migrazione, e la scelta nell'interfaccia del feed.
- Quando la disponibilità cambia, l'evento entra o esce dal feed: deve sparire anche dai calendari esterni che lo hanno già scaricato. Le tombstone diventano quindi per utente.
- Una decisione sugli eventi senza risposta: inclusi o esclusi.
- I test di interoperabilità già previsti dalla specifica.

**Pro**

- Il calendario personale mostra solo gli impegni presi.
- Incentiva a rispondere sulle disponibilità.
- Riusa proiezione, livelli di dettaglio e regole di visibilità del feed.

**Contro e rischi**

- I calendari esterni aggiornano i feed con tempi propri, che la specifica dichiara di non poter garantire: un evento appena tolto può restare visibile per ore.
- La gestione delle tombstone per utente aumenta i dati da conservare e da pulire.

**Motivazione del voto.** Piccolo miglioramento di qualità, con un punto tecnico delicato sulle rimozioni.

## 5. Formati di fogli adesivi commerciali

[QR code ed etichette per l'inventario](../inventory-qr-code-spec.md#decisioni-rinviate) — difficoltà bassa — **voto 5/10**.

Formati predefiniti dei fogli adesivi più diffusi, scelti nel dialogo di stampa delle etichette.

**Cosa esiste già**

- `LabelLayout` con `SINGLE_62X40` e `A4_GRID_3X8`.
- Il generatore PDF in memoria, con i limiti di pagine ed etichette e la cella di partenza per i fogli già usati.

**Cosa serve**

- Nuovi formati con misure di margini, passo e dimensioni dell'etichetta, e i loro limiti.
- La scelta nell'interfaccia e i test di rendering.
- Il collaudo fisico di stampa e scansione per ogni formato, che la specifica già richiede prima di attivare la funzionalità.

**Pro**

- Meno fogli sprecati e meno prove di stampa.
- Lavoro locale al generatore, senza effetti su altri domini.

**Contro e rischi**

- Le misure vanno verificate con fogli e stampanti reali: le tolleranze di stampa spostano le etichette.
- La lista dei formati va decisa su ciò che le associazioni usano davvero, quindi richiede di raccogliere richieste.
- In alternativa si può offrire un formato personalizzato con parametri, più flessibile ma più esposto a errori dell'utente.

**Motivazione del voto.** Facile, ma il beneficio riguarda un'operazione occasionale.

## 6. Copia della preparazione e modelli riutilizzabili

[Preparazione operativa dell'evento](../event-preparation-spec.md#decisioni-rinviate) — difficoltà media — **voto 8/10**.

Due comandi distinti:

- **Copia su altri eventi**: il piano di un evento (verifiche richieste, programma, materiali) viene copiato sulle occorrenze future della stessa serie o su eventi scelti.
- **Modelli**: un piano si salva come modello riutilizzabile (per esempio «Prova settimanale», «Servizio processione», «Concerto») e si applica a un nuovo evento.

**Cosa esiste già**

- `CalendarEventPreparation` con il profilo e le verifiche richieste.
- `CalendarEventProgramEntry` con traccia, ordine, durata prevista, bis e note.
- `CalendarEventMaterial` con oggetto, quantità richiesta e assegnazione.
- Le serie ricorrenti e le versioni ottimistiche di programma e materiali.

**Cosa serve**

- Per la copia: un comando che applica il piano a un insieme di eventi, con anteprima dei conflitti (eventi che hanno già un piano: sovrascrivere, unire o saltare), idempotenza e audit.
- Per i modelli: nuove tabelle per modello, voci di programma e materiali, con migrazione, gestione e applicazione.
- Esclusioni esplicite: le conferme (hash di preventivo, presenze, assenza di movimenti) non si copiano mai; dei materiali si copiano oggetto e quantità, non l'assegnazione.

**Pro**

- Le prove ricorrenti sono gli eventi più frequenti, e oggi il piano va ripetuto per ogni data.
- Meno errori e dimenticanze nel programma e nei materiali.
- Aumenta l'uso della preparazione, che oggi costa lavoro ripetitivo.

**Contro e rischi**

- La specifica ha deciso che il piano appartiene alla singola occorrenza e che le modifiche alla serie non lo sovrascrivono. La copia deve restare un'operazione esplicita e puntuale, non un'eredità.
- La «modifica massiva della preparazione di tutte le occorrenze» è fuori scope: la copia sta vicino a quel confine e va delimitata nella specifica.
- Tracce cancellate o non più pubbliche e materiali non più disponibili vanno segnalati al momento della copia.

**Motivazione del voto.** Il risparmio di tempo più grande per amministratori e archivisti, su un modello dati già esistente.

## 7. Statistiche delle presenze per socio e per sezione

Proposta, non presente nelle specifiche — difficoltà media — **voto 7/10**.

Una pagina per amministratori e direttivo che mostra, per un periodo:

- il tasso di risposta alle richieste di disponibilità;
- il tasso di presenza effettiva per socio, per strumento e per tipo di evento;
- lo scarto tra chi si è dichiarato disponibile e chi era presente.

Il socio vede soltanto i propri dati.

**Cosa esiste già**

- `CalendarEventAvailability` con utente, risposta e data della risposta.
- `CalendarEventPresence` con utente, orario di arrivo e nota.
- Gli strumenti dei soci (`user_instrument`), il [ruolo direttivo](../board-role-spec.md) e le esportazioni CSV della gestione economica come modello.

**Cosa serve**

- Query aggregate con indici adatti, un endpoint autorizzato per ruolo, la pagina con tabelle e grafici, l'esportazione CSV.
- Una specifica con le regole di riservatezza: finalità, chi vede cosa, periodo massimo consultabile.
- Una categoria degli eventi, se oggi non esiste, per l'analisi per tipo (da verificare).

**Pro**

- Il direttivo valuta l'impegno dei soci e l'organico reale delle sezioni.
- Fornisce dati oggettivi alla ripartizione dei compensi.
- Nessun dato nuovo da raccogliere.

**Contro e rischi**

- Sono dati personali e possono essere percepiti come controllo: servono una base giuridica e un'informativa adeguate, da verificare con chi segue la privacy del tenant.
- Le statistiche valgono solo se le presenze sono registrate con costanza. Gli eventi senza presenze vanno esclusi o segnalati.
- Con le [convocazioni nominali](#13-convocazioni-nominali-e-organico-per-parte) cambia il denominatore (eventi a cui il socio era convocato): sviluppandole dopo, le statistiche vanno riviste.

**Motivazione del voto.** Valore alto per il direttivo con dati già presenti; il voto sconta l'attenzione richiesta dalla privacy.

## 8. Canale e-mail per le notifiche

[Preferenze notifiche granulari](../notification-preferences-spec.md#evoluzioni-successive) — difficoltà media — **voto 7/10**.

Le notifiche (promemoria, avvisi, notifiche economiche e dell'inventario) arrivano anche via e-mail, secondo le preferenze dell'utente per categoria. Il riepilogo settimanale è un'estensione successiva dello stesso canale.

**Cosa esiste già**

- `TaurusMailSender`, oggi usato per i link di firma (`SignatureMailService`), e lo [standard grafico delle e-mail](../email-layout-standard.md) condiviso con Keycloak.
- L'outbox delle notifiche e le consegne push con tentativi, scadenza, ore silenziose e data di riepilogo (`digestLocalDate`).
- Le preferenze per categoria.

**Cosa serve**

- Come prescrive la specifica, un canale con stato, nuovi tentativi, conservazione e consenso propri, mai un effetto sincrono del `NotificationDispatcher`.
- Una tabella delle consegne e-mail e un worker dedicato.
- Le preferenze per canale, i modelli di testo per categoria e il link di disiscrizione.
- La gestione degli indirizzi non validi e dei limiti di invio, e la configurazione SMTP per installazione.

**Pro**

- Raggiunge chi non riceve i push: browser senza supporto, iPhone senza l'applicazione installata, computer condivisi.
- Lascia una traccia scritta dei promemoria importanti.
- Costo zero con il server di posta dell'associazione o dell'installazione.

**Contro e rischi**

- La consegna dipende dalla configurazione del dominio mittente (SPF, DKIM, DMARC), che è a carico di chi installa.
- Troppe e-mail diventano spam: il valore predefinito va scelto con prudenza (spento, o solo per le categorie importanti).
- I contenuti passano dai provider di posta dei destinatari: vanno ridotti al minimo.
- I servizi SMTP gratuiti hanno limiti di invio giornalieri.

**Motivazione del voto.** Copre un buco reale del push con componenti già presenti, ma richiede un canale completo e non una scorciatoia.

## 9. Esportazione completa del tenant

[Onboarding guidato](../tenant-onboarding-import-spec.md#evoluzioni-successive-compatibili) — difficoltà media — **voto 7/10**.

L'esportazione dei dati dell'associazione nello stesso formato XLSX e CSV dell'importazione iniziale, così da poterli importare in un'altra installazione o in un altro ambiente.

**Cosa esiste già**

- I modelli XLSX e CSV con sezioni e intestazioni fisse.
- I job di importazione con report XLSX.
- Le esportazioni CSV della gestione economica.

**Cosa serve**

- Un generatore che produce le sezioni dai dati correnti, in un job asincrono per i tenant grandi.
- L'autorizzazione al solo amministratore e la registrazione dell'operazione nell'audit.
- Riferimenti stabili per la nuova importazione.
- In seguito, le sezioni oggi non importabili (movimenti, assegnazioni, eventi, catalogo musicale): senza di esse l'esportazione è parziale.

**Pro**

- Permette di spostare un'associazione tra ambienti, per esempio da prova a produzione.
- L'associazione ha una copia leggibile dei propri dati e non si sente legata a Taurus.
- È una base per test con dati realistici, da anonimizzare.

**Contro e rischi**

- Con le sole sei sezioni attuali mancano eventi, catalogo, movimenti e media: non è ancora una portabilità completa.
- Il file contiene dati personali (e-mail, date di nascita): servono download tracciato, scadenza del file e avvertenze.
- Non sostituisce i backup del database.

**Motivazione del voto.** Utile per la fiducia e per le migrazioni; il valore cresce con la [voce 12](#12-importazione-di-movimenti-economici-e-assegnazioni-dellinventario).

## 10. Quote associative annuali

Proposta, non presente nelle specifiche — difficoltà media — **voto 7/10**.

Per ogni esercizio l'associazione definisce la quota (importo, scadenza, eventuali riduzioni) e vede chi l'ha pagata. Il pagamento si registra come movimento economico collegato al socio.

**Cosa esiste già**

- Gli esercizi (`AccountingYear`) e i movimenti con categoria e controparte. La controparte oggi è testo libero (`counterparty`) e non porta a un socio.
- L'anagrafica dei soci con lo stato attivo, le notifiche economiche e la dashboard.
- La ripartizione dei compensi, che collega già importi e soci.

**Cosa serve**

- Il modello della quota per esercizio, la posizione di ogni socio e il collegamento tra movimento e socio.
- Le regole per chi entra in corso d'anno o è esentato.
- I promemoria, una riga nella dashboard per il Tesoriere, l'esportazione.
- Una specifica dedicata.

**Pro**

- È un'attività centrale di ogni associazione, oggi tenuta su fogli separati.
- Collega economia e anagrafica, e dà dati pronti per assemblea e rendiconto.

**Contro e rischi**

- Le regole cambiano molto tra associazioni (quote familiari, ridotte, per i giovani, esenzioni): il modello rischia di essere troppo rigido o troppo complesso.
- Ricevute e aspetti fiscali sono fuori dal perimetro di Taurus, come già dichiarato per i compensi. Se servono ricevute va sentito un consulente.

**Motivazione del voto.** Bisogno diffuso e concreto, con una parte di analisi da fare con le associazioni.

## 11. Scanner QR nell'applicazione

[QR code ed etichette per l'inventario](../inventory-qr-code-spec.md#decisioni-rinviate) — difficoltà media — **voto 6/10**.

Il comando **Scansiona** apre la fotocamera, legge l'etichetta e apre la scheda dell'oggetto. Una modalità a raffica legge più etichette di seguito, per l'inventario annuale o per le riconsegne dopo un evento.

**Cosa esiste già**

- Gli URL delle etichette e la risoluzione nel backend (`ScanResponse`, con la vista dell'amministratore o quella del socio).
- La rotazione dei codici e l'applicazione installabile.

**Cosa serve**

- Un componente di scansione basato sulla fotocamera.
- La `Permissions-Policy` di `taurus-fe/security-headers.conf`, oggi `camera=()`, da portare a `camera=(self)`.
- Una libreria di decodifica per i browser che non hanno il rilevatore nativo, come Safari e Firefox, con verifica di licenza e dimensione.
- L'elenco degli oggetti letti nella modalità a raffica e l'inserimento manuale del numero come alternativa accessibile.

**Pro**

- Si resta nell'applicazione, senza passare dalla fotocamera di sistema e dal browser.
- L'inventario fisico annuale diventa rapido.
- Il backend è già pronto.

**Contro e rischi**

- La fotocamera dello smartphone legge già i QR e apre l'URL: il guadagno reale sta nella modalità a raffica.
- Abilitare la fotocamera allarga la superficie di sicurezza della pagina.
- Va provato su dispositivi reali, compresi telefoni economici.

**Motivazione del voto.** Utile per chi gestisce molto materiale, ma il bisogno di base è già coperto.

## 12. Importazione di movimenti economici e assegnazioni dell'inventario

[Onboarding guidato](../tenant-onboarding-import-spec.md#evoluzioni-successive-compatibili) — difficoltà media — **voto 6/10**.

Due nuove sezioni dell'importazione iniziale: i movimenti economici storici e le assegnazioni dell'inventario in corso.

**Cosa esiste già**

- La pipeline di importazione con job, righe, problemi segnalati e report.
- La modalità additiva con politiche deterministiche per dominio.
- La chiave `requestKey` sui movimenti, utile all'idempotenza.

**Cosa serve**

- Le nuove sezioni con colonne, validazioni e idempotenza per riga.
- Per le assegnazioni: l'ordine di dipendenza (prima utenti e beni) e uno stato iniziale coerente con presa visione e firma. Una firma non si può creare a posteriori: le assegnazioni importate vanno marcate come storiche o con la decisione da raccogliere.
- Per i movimenti: gli esercizi già chiusi e i trasferimenti, esclusi gli allegati.

**Pro**

- Completa il passaggio da Excel o da altri gestionali.
- Lo storico economico è consultabile da subito, senza inserimenti manuali lunghi.

**Contro e rischi**

- Le assegnazioni toccano firme e fogli di affidamento: rischio di stati incoerenti.
- I movimenti importati cambiano saldi già verificati.
- La modalità additiva non si annulla facilmente, come ricorda la specifica: serve un'anteprima molto chiara.

**Motivazione del voto.** Utile all'avvio, ma con regole delicate proprio nei domini più tutelati.

## 13. Convocazioni nominali e organico per parte

[Preparazione operativa dell'evento](../event-preparation-spec.md#decisioni-rinviate) e [Dashboard operativa](../operational-dashboard-spec.md) — difficoltà alta — **voto 8/10**.

Per ogni evento si indica chi è convocato: tutta l'associazione, alcune sezioni strumentali o singole persone. Si può anche fissare l'organico richiesto per parte, per esempio 4 clarinetti e 2 trombe. Disponibilità, promemoria, dashboard, feed e preparazione considerano solo i convocati.

**Cosa esiste già**

- Gli strumenti dei soci e l'organico della banda per tenant, introdotto dall'[editor di scrittura musicale](../music-writing-editor-spec.md).
- Le disponibilità, le presenze e la verifica sul numero minimo di partecipanti (`minimumAvailableParticipants`).
- I destinatari delle notifiche (`NotificationOutboxAudience`).

**Cosa serve**

- Il modello dei convocati per evento e per serie, con migrazione. Gli eventi esistenti restano aperti a tutta l'associazione.
- Le regole di visibilità per i non convocati.
- Il ricalcolo di `CALENDAR_RESPONSES_MISSING`: la specifica della dashboard chiede esplicitamente di sostituire l'euristica attuale con un pubblico invitato.
- La preparazione con l'organico per parte al posto del solo minimo totale, e il ricalcolo di promemoria e feed.
- L'interfaccia di scelta dei convocati.

**Pro**

- Riflette come lavorano le bande: servizi ridotti, piccoli gruppi, sezioni.
- Meno notifiche inutili a chi non è coinvolto.
- Una preparazione più precisa: «mancano 2 trombe» invece di «mancano 3 persone».

**Contro e rischi**

- Modifica trasversale a calendario, disponibilità, notifiche, feed, dashboard, preparazione e ripartizione dei compensi, con rischio di regressioni e molti test.
- Decisioni di prodotto da prendere: un socio che suona più strumenti, un non convocato che si offre, la visibilità degli eventi riservati.

**Motivazione del voto.** È la proposta con più valore funzionale. Va pianificata come progetto a sé, con una specifica completa.

## 14. Annotazioni personali sulle parti

[Anteprima e stampa degli spartiti](../score-preview-printing-spec.md#fuori-ambito) — difficoltà alta — **voto 6/10**.

Ogni musicista aggiunge sulle pagine della propria parte segni a mano libera, testo e simboli: respiri, diteggiature, indicazioni del maestro. Le annotazioni restano personali; quelle del maestro o dell'archivista si possono condividere con la sezione.

**Cosa esiste già**

- Le pagine immagine di ogni parte, l'anteprima e la presentazione.
- L'[editor delle immagini delle parti](../track-page-image-editing-spec.md), riservato agli archivisti. Quell'editor trasforma la pagina e ne crea una copia, mentre le annotazioni sono un livello separato.
- La gestione centralizzata dei media.

**Cosa serve**

- Un livello vettoriale separato dall'immagine, con coordinate relative alla pagina, salvato per utente e pagina.
- Il disegno con penna e tocco su tablet.
- La visualizzazione in anteprima, presentazione e stampa.
- Le regole quando la pagina viene sostituita da un ritaglio o da una nuova immagine: le annotazioni perdono il riferimento.
- Le autorizzazioni per la condivisione.

**Pro**

- Uso quotidiano dei musicisti, oggi fatto a matita sulla copia cartacea.
- Favorisce l'uso delle parti su tablet.
- Le pagine originali restano intatte.

**Contro e rischi**

- L'interfaccia di disegno su schermo tattile è impegnativa da fare bene.
- Ritagli e sostituzioni delle pagine invalidano le coordinate.
- La stampa con i livelli e il volume dei dati da conservare.

**Motivazione del voto.** Valore alto per i musicisti, costo alto e qualche fragilità con l'editor delle immagini.

## 15. Consultazione offline di programma e parti

[Preparazione operativa dell'evento](../event-preparation-spec.md#decisioni-rinviate) e [QR code ed etichette](../inventory-qr-code-spec.md#decisioni-rinviate), qui limitata alla sola lettura — difficoltà alta — **voto 6/10**.

Il comando **Disponibile offline** su un evento scarica il programma e le pagine delle parti che l'utente può vedere. Senza rete restano consultabili fino alla fine dell'evento.

**Cosa esiste già**

- Il service worker di Angular. Oggi `ngsw-config.json` mette in cache solo applicazione e asset, nessun dato delle API.
- L'endpoint media autorizzato e la vista personale del programma.

**Cosa serve**

- Una cache esplicita dei dati dell'evento e delle immagini.
- La cancellazione automatica dopo l'evento e allo scollegamento, e l'indicazione dello stato offline.
- La gestione dello spazio disponibile nel browser e la nuova verifica delle autorizzazioni quando torna la rete.

**Pro**

- Sfilate, processioni e concerti all'aperto avvengono spesso senza una rete affidabile.
- Il leggio digitale diventa usabile anche in quei casi.
- La sola lettura evita conflitti di sincronizzazione.

**Contro e rischi**

- Contenuti riservati salvati sul dispositivo, anche condiviso: rischi per la riservatezza e per i diritti sugli spartiti.
- Una revoca degli accessi non ha effetto finché il dispositivo resta offline.
- I browser possono rimuovere i dati salvati senza preavviso, Safari in modo più aggressivo.

**Motivazione del voto.** Bisogno reale nei servizi all'aperto, ma con rischi di riservatezza da progettare con cura.

## 16. Gestione delle manutenzioni dell'inventario

[QR code ed etichette per l'inventario](../inventory-qr-code-spec.md#decisioni-rinviate) — difficoltà alta — **voto 5/10**.

Dalle segnalazioni di guasto agli interventi di manutenzione: laboratorio o fornitore, preventivo, costo, date di consegna e ritiro, ricambi, scadenze periodiche come la revisione annuale. Il costo si collega al movimento economico.

**Cosa esiste già**

- `InventoryIssueReport` con gravità, stato (`OPEN`, `ACKNOWLEDGED`, `RESOLVED`, `DISMISSED`), note di risoluzione e foto.
- La gestione economica con movimenti e allegati, e la dashboard.

**Cosa serve**

- Le entità intervento e fornitore.
- Uno stato «in riparazione» che blocca le assegnazioni.
- Le scadenze periodiche con notifiche, il collegamento al movimento e lo storico per oggetto.
- Le nuove pagine.

**Pro**

- Lo storico dei costi per strumento aiuta a decidere quando sostituirlo.
- Nessuno strumento resta dimenticato in laboratorio.
- Chiude il ciclo guasto, riparazione, costo.

**Contro e rischi**

- La gestione dei fornitori è fuori scope anche nella preparazione degli eventi: è un'area nuova, non un'estensione.
- È una funzionalità ampia per un bisogno che molte associazioni gestiscono in modo informale.

**Motivazione del voto.** Coerente con l'inventario esistente, ma con un rapporto costo e beneficio meno favorevole.

## 17. Pacchetto ZIP o PDF dell'evento

[Preparazione operativa dell'evento](../event-preparation-spec.md#decisioni-rinviate) — difficoltà alta — **voto 4/10**.

Il download di un unico file con il programma e gli spartiti dell'evento, per strumento.

**Cosa esiste già**

- **Stampa la scaletta**, che apre l'anteprima di stampa delle pagine per strumento nel formato marcia.
- L'endpoint media autorizzato.

**Cosa serve**

- Un job asincrono con limiti di dimensione.
- L'autorizzazione verificata file per file e un file temporaneo con scadenza.
- Un PDF generato nel backend, se si vuole un PDF: oggi la stampa avviene nel browser.

**Pro**

- Un solo file da inviare o archiviare, utile a chi stampa altrove.

**Contro e rischi**

- **Stampa la scaletta** copre già gran parte del bisogno.
- Un archivio scaricato esce dal controllo degli accessi: diffusione degli spartiti e questioni di diritti.
- Costo di calcolo e di spazio. La specifica l'ha rinviato proprio per questi motivi.

**Motivazione del voto.** Beneficio marginale rispetto a ciò che esiste, con rischi sulla diffusione dei contenuti.

## 18. Aggiornamento dei dati importati con confronto campo per campo

[Onboarding guidato](../tenant-onboarding-import-spec.md#evoluzioni-successive-compatibili) — difficoltà alta — **voto 4/10**.

Una modalità che confronta un file con i dati esistenti, mostra le differenze campo per campo e applica solo quelle approvate.

**Cosa esiste già**

- L'importazione additiva e i riferimenti stabili di strumenti, utenti e conti.

**Cosa serve**

- Un motore di confronto per sezione e l'interfaccia di approvazione.
- Una strategia di annullamento propria, che la specifica richiede per ogni modalità che cambia dati esistenti.
- Regole per i campi sensibili: ruoli ed e-mail toccano Keycloak.

**Pro**

- Permette di allinearsi a un'anagrafica tenuta altrove e di fare correzioni massive.

**Contro e rischi**

- Modifiche massive di dati esistenti, compresi gli account Keycloak. Come descrive la [specifica del ruolo direttivo](../board-role-spec.md), l'account è unico per persona e condiviso tra tenant: un aggiornamento in un tenant cambia nome, e-mail e stato anche negli altri.
- Serve un annullamento affidabile, e l'uso previsto è raro.

**Motivazione del voto.** Rischio alto per un uso occasionale.

## 19. Altre lingue

[Guida introduttiva per ruolo](../guided-tour-spec.md#evoluzioni-successive) — difficoltà molto alta — **voto 3/10**.

L'interfaccia, le notifiche e le e-mail in lingue diverse dall'italiano, a scelta dell'utente.

**Cosa esiste già**

- Nessuna infrastruttura di traduzione: il `package.json` del frontend non contiene librerie di traduzione né `@angular/localize`.
- I testi italiani si trovano anche nel backend (per esempio le righe della dashboard in `InventoryOperationProvider`), nelle notifiche, nelle e-mail, nei temi Keycloak, nei documenti legali e nel sito informativo.

**Cosa serve**

- La scelta della libreria e l'estrazione di tutti i testi del frontend.
- Le chiavi di traduzione nel backend e la lingua per utente.
- Le traduzioni, la loro manutenzione e i formati di data e valuta.

**Pro**

- Apre Taurus a comunità di altra lingua, per esempio nelle zone bilingui.
- Obbliga a ordinare i testi, a vantaggio della coerenza editoriale.

**Contro e rischi**

- Lavoro esteso su ogni modulo e manutenzione continua a ogni nuova funzionalità.
- I documenti legali tradotti richiedono una revisione legale.
- Il pubblico attuale è italiano.

**Motivazione del voto.** Costo molto alto per un bisogno oggi non espresso.

## 20. Sincronizzazione bidirezionale dei calendari

[Feed calendario esterno](../external-calendar-feed-spec.md#evoluzione-futura-verso-la-sincronizzazione-bidirezionale) ed [Eventi ricorrenti](../recurring-calendar-events-spec.md#fuori-ambito-per-la-prima-versione) — difficoltà molto alta — **voto 2/10**.

Gli eventi di Taurus si modificano anche da Google Calendar o Outlook, e le modifiche tornano in Taurus.

**Cosa esiste già**

- Il feed ICS in sola lettura, con `calendar_uid`, `calendar_sequence`, la proiezione minimizzata dell'evento e i test di interoperabilità.

**Cosa serve**

Lo elenca la specifica del feed:

- connettori OAuth distinti per provider e consenso granulare;
- associazione degli account e gestione dei conflitti;
- webhook o polling, idempotenza e audit delle modifiche remote.

**Pro**

- Chi usa Google o Outlook gestisce tutto da lì.

**Contro e rischi**

- Costo alto di sviluppo e di manutenzione, con API esterne che cambiano.
- La registrazione dell'applicazione presso Google e Microsoft può richiedere una verifica per l'accesso ai calendari.
- Modifiche fatte fuori da Taurus aggirano le regole su disponibilità, preparazione e serie.
- Il feed copre già la lettura, che è il bisogno principale.

**Motivazione del voto.** Costo e rischi sproporzionati rispetto al beneficio.

## Proposte scartate

Valutate e lasciate fuori perché il beneficio è troppo basso rispetto al costo o al rischio:

- **Aggiornamento in tempo reale via SSE o WebSocket** della dashboard e del contatore delle notifiche: nessuna infrastruttura presente, e un aggiornamento all'apertura della pagina basta.
- **NFC e RFID** per l'inventario: richiedono hardware e un supporto dei browser limitato.
- **Promemoria `VALARM` nel feed ICS**: duplicherebbero i promemoria push, con il rischio di avvisi doppi.
- **Filtri dell'anteprima ricordati tra le sessioni**: miglioramento minimo.
- **Approvazione formale del programma** e congelamento di presenze e consuntivo: nessuna richiesta concreta dalle associazioni.

## Ordine consigliato

1. Le [nuove voci della dashboard](#1-nuove-voci-nella-dashboard-operativa): poco lavoro, beneficio immediato.
2. La [copia della preparazione e i modelli](#6-copia-della-preparazione-e-modelli-riutilizzabili): il risparmio di tempo più grande.
3. Le [convocazioni nominali](#13-convocazioni-nominali-e-organico-per-parte), come progetto a sé con una specifica completa.

Dipendenze da tenere presenti:

- Le [statistiche delle presenze](#7-statistiche-delle-presenze-per-socio-e-per-sezione) conviene svilupparle dopo le convocazioni, che ne cambiano il calcolo.
- L'[esportazione del tenant](#9-esportazione-completa-del-tenant) vale di più dopo l'[importazione di movimenti e assegnazioni](#12-importazione-di-movimenti-economici-e-assegnazioni-dellinventario).
- Il riepilogo settimanale delle notifiche richiede prima il [canale e-mail](#8-canale-e-mail-per-le-notifiche).

Ogni proposta scelta richiede una specifica approvata e una voce nel catalogo prima dello sviluppo, come prevede la [governance della documentazione](../documentation-implementation-alignment-spec.md).

Questo report sta in `docs/reports/`: il validatore controlla solo i file al primo livello di `docs/`, quindi non richiede una voce nel catalogo e non compare in `features.md`.
