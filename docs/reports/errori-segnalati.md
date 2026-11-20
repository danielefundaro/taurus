# Errori segnalati

Segnalazioni del 2026-12-11 e, per l'errore 6, del 2026-12-12. Tutti e sei gli errori sono corretti e il 2026-12-12 le correzioni sono state provate nell'applicazione con esito positivo. Resta rinviato solo il processo separato per la conversione dei PDF (errore 4).

Per ogni errore il documento riporta:

- il comportamento osservato e quello atteso;
- le decisioni già prese;
- la causa probabile;
- la correzione proposta;
- i punti ancora aperti.

Le cause vengono da una lettura del codice: nessun errore è stato riprodotto in un'istanza in esecuzione. Le correzioni sono verificate dai test automatici e, il 2026-12-12, provate dall'utente nell'applicazione.

Il report non è una specifica e non fa parte del catalogo `docs/features.json`. Percorsi abbreviati: `be/` = `taurus-be/src/main/java/com/fundaro/zodiac/taurus/`, `fe/` = `taurus-fe/src/app/`.

## Quadro d'insieme

| # | Errore | Moduli | Causa | Punti aperti | Stato |
| ---: | --- | --- | --- | ---: | --- |
| 1 | [Toast di errore sul conteggio delle notifiche](#1-toast-di-errore-sul-conteggio-delle-notifiche) | FE | Individuata | 0 | Corretto e provato il 2026-12-12 |
| 2 | [Sfondo nero nel modale di manipolazione PDF](#2-sfondo-nero-nel-modale-di-manipolazione-pdf) | FE | Individuata | 0 | Corretto e provato il 2026-12-12 |
| 3 | [Tema e colore primario persi dopo refresh o login](#3-tema-e-colore-primario-persi-dopo-refresh-o-login) | FE | Individuata | 0 | Corretto e provato il 2026-12-12 |
| 4 | [Il caricamento di un PDF voluminoso blocca l'applicazione](#4-il-caricamento-di-un-pdf-voluminoso-blocca-lapplicazione) | FE, BE | Il log dei `byte[]` in `dev`, la più probabile | 0 | Corretto e provato il 2026-12-12; processo separato rinviato |
| 5 | [Rotazione e ritaglio riuniscono le metà della pagina](#5-rotazione-e-ritaglio-riuniscono-le-metà-della-pagina) | BE, documentazione | Comportamento previsto dalla specifica | 0 | Corretto e provato il 2026-12-12 |
| 6 | [Stato non tradotto nel dettaglio di tracce, album ed eventi](#6-stato-non-tradotto-nel-dettaglio-di-tracce-album-ed-eventi) | FE | Individuata | 0 | Corretto e provato il 2026-12-12 |

## 1. Toast di errore sul conteggio delle notifiche

**Osservato.** Quando `GET /api/notices/unread/count` fallisce compare il toast di errore. Lo stesso vale per `GET /api/tenant-features/current`.

**Atteso.** Nessun toast: il conteggio è una lettura in background e il badge resta all'ultimo valore noto.

**Decisioni del 2026-12-11.**

- Il silenzio vale solo per le richieste delle notifiche, cioè per il conteggio dei non letti. Le altre letture in background non cambiano.
- Aggiunta successiva dello stesso giorno: il silenzio vale anche per `GET /api/tenant-features/current`, la lettura delle funzionalità attive del tenant.
- Il toast che spiega la fine della sessione resta visibile anche quando nasce da una richiesta del conteggio.

**Causa.** Il conteggio è richiesto da tre punti:

- `fe/service/notification-center.service.ts` ogni 30 secondi e a ogni ritorno sulla finestra. L'errore è intercettato con `catchError(() => EMPTY)`, ma a quel punto l'interceptor ha già mostrato il toast;
- `fe/app.component.ts` ogni 5 minuti con `setInterval`, senza gestione dell'errore e senza mai fermarsi. Duplica il polling precedente;
- `fe/pages/dashboard/dashboard.component.ts` all'apertura della dashboard.

`fe/interceptor/http-interceptor.service.ts` mostra un toast per ogni errore che il chiamante non dichiara gestito con `HANDLED_ERRORS`. `excludedRoutes` contiene già `api/notices` e `/count`, ma esclude quelle richieste solo dallo spinner, non dai toast.

**Correzione.**

- `withHandledErrors(['*'])` non bastava: `endSession` mostra il proprio toast con lo stesso `notify`, che rispetta gli errori gestiti, e avrebbe nascosto anche il toast di sessione scaduta.
- `fe/service/api-error-context.ts` ha il nuovo token `SILENT_ERRORS`, impostato con `withSilentErrors()`. Per una richiesta così l'interceptor non mostra toast e non cambia pagina: senza questa seconda regola, un 403 o un 404 sul conteggio avrebbero aperto le pagine «forbidden» o «notfound». La fine della sessione, anche dopo un rinnovo del token non riuscito, mostra il toast e fa il logout come prima.
- `NoticesService.countUnread` imposta il token, quindi vale per tutti i chiamanti.
- Il polling di `app.component.ts` è tolto. La dashboard ignora l'errore e lascia il badge all'ultimo valore.
- `TenantFeatureService.refresh` imposta lo stesso token sulla lettura di `tenant-features/current`. La richiesta parte ogni minuto, al ritorno sulla finestra, all'apertura di menu, barra superiore, layout e profilo e dalla guardia delle pagine legate a una funzionalità. Tutti questi chiamanti ignorano già l'errore, e la guardia riporta alla home: le funzionalità restano quelle dell'ultima lettura riuscita. Non cambia la lettura delle capacità del tenant (`tenant-features/capabilities`).

**Verifica.** Cinque casi in `fe/interceptor/http-interceptor.service.spec.ts`: errore 500 sul conteggio senza toast, 403 e 404 senza cambio di pagina, errore 500 sulle funzionalità del tenant senza toast, utente disattivato con toast e logout, rinnovo del token non riuscito con toast e logout. `fe/service/tenant-feature.service.spec.ts` verifica che la lettura delle funzionalità imposti il token. Provato dall'utente nell'applicazione il 2026-12-12.

**Punti aperti.** Nessuno.

## 2. Sfondo nero nel modale di manipolazione PDF

**Osservato.** Con il tema chiaro, l'area di lavoro del modale di manipolazione PDF ha lo sfondo nero.

**Atteso.** Un grigio chiaro, come nel modale «Modifica immagine».

**Decisioni del 2026-12-11.** Con il tema scuro lo sfondo diventa il grigio scuro del tema.

**Causa.** In `fe/dialogs/pdf-manipulator-dialog/pdf-manipulator-dialog.component.scss`, riga 174, `.crop-canvas-area` ha lo sfondo fisso `#111`. Il modale immagine usa invece il token del tema: `fe/dialogs/image-editor-dialog/image-editor-dialog.component.scss`, riga 66, `background: var(--p-content-hover-background)`.

**Correzione.** `.crop-canvas-area` usa ora `var(--p-content-hover-background)`, come il modale immagine. Le zone di ritaglio sono disegnate sopra l'immagine della pagina, non sul fondo, quindi restano leggibili.

**Verifica.** Nessun test automatico copre il colore. Provato dall'utente nell'applicazione il 2026-12-12; per la PR restano da allegare gli screenshot dei due temi.

**Punti aperti.** Nessuno.

## 3. Tema e colore primario persi dopo refresh o login

**Osservato.** Se si passa da tema chiaro a scuro, o si cambia il colore primario, dopo un refresh o un nuovo login la scelta torna quella predefinita.

**Atteso.** La scelta resta finché l'utente non la cambia.

**Decisioni del 2026-12-11.**

- Tra copia locale e server prevale il server.
- Come quelle salvate nel database, le preferenze locali sono distinte per utente e per tenant.
- La stessa regola vale per lo stato del menu (`staticMenuDesktopInactive`, `overlayMenuActive` e simili).

**Causa.** Tre difetti, emersi in parte durante la correzione:

1. **Valori predefiniti salvati sul server.** In `fe/service/layout.service.ts` un `effect` del costruttore salvava la configurazione con `saveConfig` già alla prima esecuzione, quando conteneva ancora i valori predefiniti (`Aura`, `emerald`, tema chiaro, menu `static`). Se la copia locale valeva `darkTheme = true` con un `id`, la sovrascriveva con `false` e inviava `PUT /api/preferences/{id}`, in gara con la lettura delle preferenze di `fe/app.component.ts`.
2. **Copia locale svuotata all'uscita.** `fe/app.component.ts` svuotava tutto `localStorage` all'evento `window:unload`. Nei browser che lo eseguono, ogni refresh e ogni login partivano senza copia locale, quindi dal tema predefinito. Lo svuotamento cancellava anche il dispositivo MIDI scelto, salvato da `fe/service/midi-input.service.ts`. Una prima versione di questo documento diceva, sbagliando, che `LocalStorageService.clear()` non aveva chiamanti.
3. **Colore primario non applicato.** Il configuratore applicava preset, colore primario e superficie al tema di PrimeNG solo in `ngOnInit`. Nella barra in alto è caricato con `@defer (on idle)`: se le preferenze del server arrivavano dopo, la configurazione cambiava ma il tema restava quello di prima.

Inoltre le chiavi in `localStorage` (`darkTheme`, `primary`, …) non contenevano né utente né tenant: chi accedeva dallo stesso browser con un altro utente o un altro tenant ereditava le scelte precedenti.

**Correzione.**

- **Chiavi per utente e tenant.** `fe/service/local-storage.service.ts` scrive ogni chiave come `<tenant>:<sub>:<chiave>`, con il `sub` di Keycloak. Senza sessione, come nelle pagine pubbliche, usa `public:<chiave>`. Vale per tutti gli utilizzatori: layout, viste a elenco o griglia (`ListLayoutService`) e `UserPreferenceService`. Le vecchie chiavi senza utente e tenant sono ignorate e restano nel browser.
- **Prima la copia locale.** `LayoutService` legge la copia locale nel costruttore, così la prima schermata ha subito tema e menu dell'utente. Il tema scuro viene applicato senza la transizione di un cambio.
- **Nessun salvataggio prima della lettura.** Finché le preferenze del server non sono lette, i cambiamenti restano nella copia locale. In modalità bootstrap e nelle pagine pubbliche le preferenze non vengono mai lette, quindi restano locali come prima.
- **Prevale il server.** `app.component.ts` passa le preferenze lette a `LayoutService.hydrate`, che le applica e sostituisce la copia locale. Le chiavi che il server non ha ancora vengono create con i valori in uso.
- **Salvataggi successivi.** Dopo la lettura ogni cambiamento aggiorna la preferenza sul server, o la crea la prima volta, senza rileggere tutte le preferenze per ogni chiave come prima. Un valore cambiato mentre il server salva il precedente viene inviato di nuovo.
- **Niente più svuotamento all'uscita.** È tolto lo svuotamento di `localStorage` all'evento `unload`, insieme al metodo `clear()`, rimasto senza chiamanti.
- **Tema sempre allineato.** Il configuratore applica preset, colore primario e superficie a ogni cambio della configurazione, anche quando arriva dal server.

**Verifica.**

- `fe/service/layout.service.spec.ts` copre sette casi:
  - copia locale applicata all'avvio;
  - nessun salvataggio sul server prima della lettura;
  - prevalenza del server sulla copia locale;
  - ripristino dello stato del menu;
  - salvataggio di un cambio;
  - creazione, una volta sola, delle preferenze mancanti;
  - nuovo invio di un valore cambiato durante il salvataggio.
- `fe/service/local-storage.service.spec.ts` verifica le copie separate per utente e tenant, la chiave delle pagine pubbliche e le vecchie chiavi ignorate.
- Provato dall'utente nell'applicazione il 2026-12-12.

**Punti aperti.** Nessuno.

## 4. Il caricamento di un PDF voluminoso blocca l'applicazione

**Osservato.**

- Durante il caricamento di un PDF di 26 MB il frontend mostra lo spinner di attesa e non permette di fare altro.
- Il backend continua a elaborare a lungo, probabilmente le pagine. Se intanto si forza il logout e si accede di nuovo, il login con Keycloak riesce, ma l'API non risponde e la dashboard non si carica.

**Atteso.** Il caricamento resta asincrono: l'applicazione è utilizzabile durante l'invio e durante l'elaborazione.

**Decisioni del 2026-12-11.**

- Il limite di 500 MB (`max-file-size`) resta invariato.
- Anche la risoluzione di 300 DPI resta invariata.
- Spostare la conversione in un processo separato richiede un'analisi approfondita: per ora non si fa e il punto verrà ripreso in seguito.

**Causa lato frontend, individuata.** `fe/interceptor/http-interceptor.service.ts` attiva lo spinner globale (`loadingService.loading`) per ogni richiesta non elencata in `excludedRoutes`. `POST /api/tracks/stream` e `POST /api/tracks/{id}/stream` non sono esclusi, quindi lo spinner copre l'applicazione per tutto l'invio del file e il salvataggio sul server. `fe/dialogs/add-files-dialog` si chiude solo alla risposta.

**Causa lato backend.** L'endpoint è già asincrono: salva il file con `queueUploadFilesService.saveStream`, accoda il job su RabbitMQ e risponde `202`. L'elaborazione però avviene in `be/rabbitmq/Receiver.java`, nella stessa JVM dell'API:

- `be/utils/Converter.java` (`pdfToImage`) carica l'intero PDF in memoria con `Loader.loadPDF(byte[])` e rasterizza ogni pagina a 300 DPI a colori. Una pagina A4 a 300 DPI misura circa 2480 × 3508 pixel, cioè decine di MB come `BufferedImage`;
- `PdfProcessingService.buildSheets` carica di nuovo l'intero PDF per l'analisi della struttura;
- le pagine senza testo vengono lette dal servizio OMR.

Dato che Keycloak resta operativo e si blocca l'API, il problema è nella JVM del backend. Le ipotesi più probabili sono pressione sulla memoria con pause del garbage collector, oppure saturazione della CPU.

Due osservazioni dalla lettura del codice:

- **Nessun ciclo di rielaborazione.** Un messaggio rifiutato non torna in coda (`default-requeue-rejected: false`), e `UploadJobRecovery` chiude in `ERROR` i job fermi da più di 30 minuti, senza riaccodarli. L'elaborazione continua osservata è quindi un'unica conversione lunga.
- **Due consumatori sulla coda dei caricamenti.** La coda `queue-upload-files` sembra avere due consumatori: `@RabbitListener` su `Receiver` e il `SimpleMessageListenerContainer` dichiarato in `be/config/RabbitMQConfig.java`, che inoltra allo stesso `Receiver.receive`. Due caricamenti ravvicinati vengono quindi convertiti in parallelo. Confermato dal codice e corretto: vedi la misura qui sotto.

**Misura della conversione, 2026-12-11.** Per verificare l'ipotesi della memoria ho convertito un PDF sintetico con `Converter.pdfToImage` e il vero `ImageTransformationService`, fuori dall'applicazione. Il PDF pesa 40 MB, ha 30 pagine con un JPEG da 2480 × 3508 pixel ciascuna (300 DPI), e ogni pagina viene ruotata a sinistra e divisa «sinistra/destra», quindi produce 60 immagini. Non è il PDF della segnalazione.

| Heap massimo | Codice | Durata | Raccolte del GC | Pause del GC in totale |
| --- | --- | ---: | ---: | ---: |
| 512 MB | prima | 87,8 s | 399 | 0,44 s |
| 512 MB | dopo | 72,8 s | 226 | 0,18 s |
| 384 MB | prima | 75,9 s | 593 | 0,67 s |
| 384 MB | dopo | 74,1 s | 313 | 0,26 s |

- La conversione usa un solo thread, circa 2,5 secondi a pagina, e completa anche con 384 MB di heap, con meno di un secondo di pause del GC in tutto. La memoria della conversione non basta quindi a spiegare un'API ferma per minuti, almeno con un heap di 384 MB o più.
- PDFBox 3.0.8 tiene in cache, con riferimenti soft, ogni immagine del documento e i suoi pixel decodificati, finché il documento non si chiude (`DefaultResourceCache.put` e `PDImageXObject.cachedImage`, verificati nel bytecode). Senza quella cache le raccolte del GC si dimezzano e le pause calano di circa il 60 per cento; la durata cambia poco.
- Il consumatore doppio è confermato dal codice: lo diceva anche un commento di `UploadJobPipelineIT`, che per fermare il consumo doveva fermare entrambi i container. Con due PDF caricati insieme, quindi, la conversione occupava due core.

**Causa probabile: il log del profilo `dev`, 2026-12-11.** Segnalata dopo la misura, che girava senza Spring e non poteva vederla. In profilo `dev` è attivo `be/aop/logging/LoggingAspect.java`, e `com.fundaro.zodiac.taurus` è a DEBUG. All'uscita di ogni metodo di servizio, repository o risorsa REST l'aspetto passa il risultato a SLF4J, che scrive gli array elemento per elemento: un `byte[]` diventa `[37, 80, 68, 70, …]`, verificato con SLF4J 2.0.9. Gli argomenti invece passavano da `Arrays.toString`, che scrive solo `[B@…`.

- `TenantStorageService.read` restituisce il contenuto di un file. Lo chiama `MediaServiceImpl.getContent`: il worker per il PDF caricato, l'API per ogni immagine delle parti mostrata nel dettaglio della traccia.
- Per un PDF di 26 MB la riga di log supera i cento milioni di caratteri, da costruire in memoria e da scrivere sulla console.
- L'appender di Logback scrive una riga alla volta. In `dev` ogni richiesta dell'API registra log in DEBUG, quindi tutte attendono la fine di quella scrittura.
- Il quadro torna con i sintomi: backend sempre al lavoro, API ferma dopo il login, Keycloak, un processo separato, sempre operativo. Resta da confermare riproducendo il caricamento in `dev`. In produzione l'aspetto non è registrato.
- Sono esposti allo stesso modo gli altri metodi intercettati che restituiscono `byte[]`: `ScorePlaybackService.playbackFile`, `ArrangementVersionService.content`, `ScoreFragmentService.content` e i report e modelli dell'onboarding.

**Correzione.**

- **Frontend:**
  - `fe/service/loading.service.ts` ha il nuovo token di contesto `WITHOUT_LOADING` (`withoutLoading()`): per una richiesta così l'interceptor non attiva lo spinner globale;
  - `TracksService.uploadPdf` imposta il token e chiede gli eventi di avanzamento dell'invio (`reportProgress`), che passa al chiamante come percentuale;
  - il modale «Carica spartito» e la scheda «File PDF» del dettaglio della traccia mostrano una barra con la percentuale inviata e, al 100 per cento, «Salvataggio del file sul server…». Il resto dell'applicazione resta utilizzabile; il modale resta aperto fino alla risposta `202`;
  - dopo la risposta l'elaborazione si segue, come prima, dallo stato del job nel dettaglio della traccia.
- **Backend**, senza toccare limite, risoluzione e architettura:
  - un solo consumatore sulla coda dei caricamenti: tolti da `be/config/RabbitMQConfig.java` il `SimpleMessageListenerContainer` e il `MessageListenerAdapter`. Resta il `@RabbitListener` di `Receiver`, ora con `concurrency = "1"` esplicito, che usa la configurazione di Spring Boot: i messaggi rifiutati vanno ancora nella coda di scarto;
  - `Converter.pdfToImage` usa `RenderOnceResourceCache` (`be/utils/pdf`), che non tiene in cache le immagini; font e spazi colore restano in cache;
  - `LoggingAspect` scrive un array come tipo e lunghezza, per esempio `byte[27262976]`, sia negli argomenti sia nel risultato e nella riga degli argomenti non validi. Gli altri valori restano come prima.
- **Non fatti, perché la misura non li giustifica:**
  - leggere il PDF da file temporaneo invece che da `byte[]`: il file viene già letto una volta per verificarne l'integrità (SHA-256), e PDFBox lavora sullo stesso array senza copiarlo;
  - evitare il secondo caricamento in `buildSheets`: riusa lo stesso array, legge solo struttura e testo e non decodifica le immagini.

**Verifica.**

- Frontend: test dell'interceptor (nessuno spinner per una richiesta con `WITHOUT_LOADING`), di `TracksService` (token, avanzamento al 25 e al 100 per cento, job restituito) e del dettaglio della traccia (percentuale mostrata durante l'invio). Passano tutti i 1284 test Karma, la copertura resta sopra la baseline e la build di produzione riesce.
- Backend: `RenderOnceResourceCacheTest`, i test di `Converter`, `Receiver` e `PdfProcessingService`, `RabbitMqBrokerIT` e `UploadJobPipelineIT`, con il nuovo caso `convertsOnePdfAtATime`: il broker vede un solo consumatore sulla coda. `LoggingAspectTest` verifica, su un appender di Logback, che un `byte[]` passato e restituito compaia come `byte[4]` e `byte[5]`.
- `./mvnw verify` completo con `-Dtaurus.test.requireDocker=true`: 1406 test unitari e 317 d'integrazione passano, la soglia di copertura è rispettata.
- Il 2026-12-12 il caricamento è stato riprovato nell'applicazione in profilo `dev`, dopo tutte le correzioni: ora funziona. Le correzioni sono state provate insieme, quindi la prova non distingue quale abbia sbloccato l'API; il log dei `byte[]` resta la causa più probabile.

**Punti aperti.** Nessuno.

**Note.**

- Rinviato: conversione in un processo separato, da riprendere con un'analisi dedicata.
- Se l'API dovesse bloccarsi di nuovo durante un caricamento, servono, mentre non risponde:
  - un thread dump del backend: `jcmd <pid> Thread.print`, oppure `/management/threaddump` se risponde;
  - l'uso di CPU dei container del backend e del servizio OMR (`docker stats`);
  - le connessioni attive di Hikari e le pause del GC da `/management/prometheus` (`hikaricp_connections_active`, `jvm_gc_pause_seconds`).

## 5. Rotazione e ritaglio riuniscono le metà della pagina

**Osservato.** Il file di partenza è una pagina PDF con due pagine affiancate, ruotate di 90 gradi. Si applicano la rotazione a sinistra e la divisione «sinistra/destra». Al termine dell'elaborazione la parte contiene una sola immagine con le due metà, dritte e nell'ordine giusto, impilate una sopra l'altra. Gli screenshot della segnalazione non sono salvati nel repository; il caso si riproduce con qualunque scansione di due pagine affiancate.

**Atteso.** Ogni ritaglio diventa una pagina distinta.

**Decisioni del 2026-12-11.**

- Ogni ritaglio diventa un'immagine, cioè una pagina distinta.
- Il riconoscimento dello strumento opera sulla singola immagine e smista le immagini per strumento: le immagini di strumenti diversi finiscono in parti diverse, una per strumento.
- Quando lo strumento non si riconosce, i ritagli diventano pagine della stessa parte.
- Lo smistamento per immagine vale per tutte le pagine del PDF, anche per quelle senza ritagli.
- L'OCR legge solo la parte alta di ogni immagine, dove di solito c'è il nome dello strumento.
- Le tracce già elaborate restano come sono.

**Causa.** Il codice fa ciò che chiede la specifica, che va quindi cambiata:

- [track-pdf-manual-editing-spec.md](../track-pdf-manual-editing-spec.md) prevede, nella riga «Crop multiplo», che le zone siano «unite verticalmente in una sola immagine», una per ogni pagina PDF. Il criterio di accettazione 9 lo ribadisce;
- `be/utils/Converter.java` (`pdfToImage`) applica la ricetta e chiama `combineVertically` sui risultati;
- `PdfProcessingService.buildSheets` raggruppa le immagini in parti per indice di pagina PDF. I gruppi vengono dai segnalibri del PDF (`PdfStructureAnalyzer.analyzePageGroups`); senza segnalibri l'intero PDF diventa una sola parte;
- lo strumento si cerca solo sulla prima pagina di ogni gruppo: prima nel testo del 20 per cento sinistro della pagina, poi con l'OCR del servizio OMR se il testo manca. Il titolo del segnalibro diventa la descrizione della parte.

Rotazione e ritaglio sono applicati correttamente: le coordinate delle zone si riferiscono all'immagine già ruotata e le metà risultano dritte e complete.

L'editor delle immagini di pagina si comporta già come deciso. Secondo [track-page-image-editing-spec.md](../track-page-image-editing-spec.md), criterio 6, lì «Salva immagine» crea un asset per ogni zona.

**Correzione.** Fatta nel backend il 2026-12-11, con le specifiche aggiornate. Nessuna migrazione: le tracce già elaborate restano come sono.

- `Converter.pdfToImage` restituisce un elenco di immagini (`ConvertedImage`), una per zona nell'ordine delle zone, senza `combineVertically`. Vale anche per le annotazioni legacy con soli ritagli. Le pagine escluse non producono immagini. Ogni immagine porta la pagina di origine e la posizione sulla pagina della propria fascia sinistra (`PageArea`), riportata indietro attraverso le rotazioni di 90°; il raddrizzamento fine viene ignorato.
- `PdfProcessingService.buildSheets` cerca lo strumento su ogni immagine, con o senza ritagli, in quest'ordine:
  1. il testo del PDF nella fascia sinistra dell'immagine, il 20 per cento della sua larghezza. Senza ritagli coincide con il 20 per cento sinistro della pagina usato prima;
  2. se il testo non dà righe utili, l'OCR della sola fascia alta dell'immagine. Il backend la ritaglia prima dell'invio e il servizio OMR resta invariato. L'altezza è il nuovo parametro `application.pdf-processing.ocr.top-band`, il 25 per cento, valore iniziale da tarare su scansioni reali. Una riga conta se cade nel 20 per cento sinistro dell'immagine o nel suo 15 per cento superiore, misurato sull'immagine intera;
  3. se l'immagine non nomina strumenti, il titolo del segnalibro che copre la sua pagina.
- Le immagini si smistano nell'ordine di lettura:
  - le immagini che nominano gli stessi strumenti formano una parte. Contano anche i numeri d'ordine: «Clarinetto 1°» e «Clarinetto 2°» restano parti distinte anche quando il tenant ha un solo strumento «Clarinetto»;
  - un'immagine che non nomina strumenti va nella parte dell'immagine che la precede, come una pagina successiva senza intestazione;
  - le prime immagini senza strumento formano una parte senza strumenti. Non viene marcata `needsReview`, come le parti senza strumenti di prima.
- I segnalibri non decidono più i gruppi: il titolo del segnalibro della prima immagine di una parte ne diventa la descrizione.
- Specifiche aggiornate:
  - [track-pdf-manual-editing-spec.md](../track-pdf-manual-editing-spec.md): riga «Crop multiplo», pipeline, componenti, test e criterio 9;
  - [omr-text-recognition-spec.md](../omr-text-recognition-spec.md): nuova sezione «Smistamento per immagine», flusso, configurazione e casistiche;
  - [track-instrument-suggestions-spec.md](../track-instrument-suggestions-spec.md): nota sul contesto e sul flusso;
  - le note delle due voci nel catalogo.
- Nel modale di manipolazione PDF il suggerimento sotto «Zone di ritaglio» ora dice che ogni zona diventa una pagina distinta, invece che le zone vengono unite verticalmente.

Effetto sui PDF senza ritagli: un PDF senza segnalibri, che oggi diventa una sola parte, viene diviso in una parte per strumento riconosciuto. Le pagine senza intestazione seguono la parte della pagina precedente.

Costo del riconoscimento: le immagini da leggere passano da una per parte a una per immagine senza testo. Leggerne solo la fascia alta riduce i dati inviati e il tempo di lettura di ciascuna, ma l'elaborazione complessiva resta più lunga di prima: va considerato insieme all'errore 4.

**Verifica.**

- Test unitari nuovi o aggiornati: `ConverterTest` (un'immagine per zona, anche per i ritagli legacy; pagine escluse senza immagini; fascia del nome di una zona ruotata), `PdfProcessingServiceTest` (smistamento per strumento, prime immagini senza strumento, numeri d'ordine, segnalibro come riserva e descrizione, testo di due zone della stessa pagina, invio della sola fascia alta) e `InstrumentNamesTest` (numeri d'ordine).
- `UploadJobPipelineIT` passa con un PDF vero, su PostgreSQL e RabbitMQ in Docker.
- `./mvnw verify` completo con `-Dtaurus.test.requireDocker=true`: 1403 test unitari e 316 d'integrazione passano, la soglia di copertura è rispettata.
- Nel frontend passano i test del modale di manipolazione PDF.
- Provato dall'utente nell'applicazione il 2026-12-12. La fascia alta resta al valore iniziale del 25 per cento: si può cambiare con `application.pdf-processing.ocr.top-band` se su altre scansioni il nome dello strumento sta più in basso.

**Punti aperti.** Nessuno.

## 6. Stato non tradotto nel dettaglio di tracce, album ed eventi

**Osservato.** Segnalato il 2026-12-12. Aprendo il dettaglio di una traccia, di un album o di un evento, il campo «Stato» mostra il codice grezzo, per esempio `DRAFT`, invece di «Bozza». Dopo aver scelto uno stato dall'elenco compare l'etichetta tradotta, fino al refresh successivo.

**Atteso.** Il campo mostra sempre l'etichetta tradotta, anche subito dopo il caricamento.

**Causa.** I tre campi usavano un `p-autocomplete` con `optionValue="code"` e come suggerimenti l'elenco degli stati, in `fe/pages/tracks/detail/detail.component.html`, `fe/pages/albums/detail/detail.component.html` e `fe/pages/calendar-events/detail/detail.component.html`. In PrimeNG 22.1.4 l'AutoComplete, quando il modello riceve dall'esterno una stringa, cerca l'opzione corrispondente confrontando la stringa con l'intero oggetto `{ name, code }`. Il confronto non riesce mai, quindi il campo mostra la stringa così com'è. Scegliendo un'opzione dall'elenco, invece, il componente conserva l'oggetto e ne mostra l'etichetta. Le altre viste dello stato, cioè le etichette negli elenchi, il programma della preparazione e i documenti legali, traducono già il codice con `StateLabelsMap`.

**Correzione.** I tre campi sono ora un `p-select` con le stesse opzioni, `optionLabel="name"` e `optionValue="code"`. Gli stati sono un elenco fisso di tre voci, quindi la ricerca testuale dell'AutoComplete non serviva. Il Select trova l'opzione confrontando il codice e mostra l'etichetta anche al caricamento. I metodi `filterStates` e i campi `autoFilteredStatesLabels` sono stati rimossi; resta un campo `states` in sola lettura. Non cambiano il valore salvato, i ruoli che vedono il campo né l'identificativo usato dalle etichette.

**Verifica.**

- Nuovo test `fe/constants/state.enums.spec.ts`: con lo stato `DRAFT` letto dal modello il campo mostra «Bozza» prima di qualsiasi scelta. Una prova temporanea con il vecchio `p-autocomplete` ha mostrato `DRAFT`, confermando la causa; la prova non è stata conservata.
- `npm run test:coverage`: 1285 test Karma passano e la copertura resta sopra la baseline. La build di produzione riesce.
- Provato dall'utente nel browser il 2026-12-12.

**Punti aperti.** Nessuno.
