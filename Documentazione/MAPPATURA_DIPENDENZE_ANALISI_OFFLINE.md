# Mappatura dipendenze — analisi tiro offline legacy

- Branch esaminato: `Validation-1.0`
- Commit backend esaminato: `978dfa2e76d3c9c9a8e18a8d33f7c5b4eda9bfbd`
- Commit mobile esaminato: `16220a66da243639d60031d87f7d1c3c8770f33d`
- Stato: **audit statico FE/BE approfondito; quattro verifiche eseguite fino al limite delle evidenze disponibili. Verifica globale locale non eseguibile senza clone, database remoto non accessibile, consumer esterni non certificabili**
- Autorizzazione: **sola analisi/documentazione**. Nessun codice applicativo, endpoint, dato o asset è stato modificato o rimosso.

## 1. Scopo e perimetro

Questa mappa separa il sistema storico di analisi video/tiro offline dal workout live attuale. L'obiettivo è recuperare e valutare gli algoritmi di parabola e metriche prima di dismettere il vecchio flusso offline, senza coinvolgere la pipeline live, i dati workout o i servizi media condivisi.

La verifica è stata eseguita sui sorgenti e sugli alberi Git dei repository al commit indicato. Non è stata eseguita sull'app installata, sul backend in esecuzione, sul database remoto o sul bucket Supabase di produzione. Non sono disponibili in questo ambiente i clone locali dei repository: non è quindi possibile eseguire `rg`/grep ricorsivo sul checkout locale. Inoltre GitHub Code Search REST indicizza esclusivamente il branch predefinito e non il branch `Validation-1.0`; non può essere usato come prova di assenza di riferimenti su questo branch ([documentazione GitHub](https://docs.github.com/en/rest/search/search?apiVersion=2022-11-28)). I call-site qui descritti derivano da ispezione mirata dei file del branch, dagli alberi Git e dagli audit statici già registrati; non costituiscono prova runtime o certificazione di assenza di riferimenti in file non ispezionati.

## 2. Mappa sintetica dei flussi

### 2.1 Flusso mobile video offline

```text
DynamicTabNavigator / SCREEN_MAP["video_analysis"]
  -> VideoAnalysisHomeScreen
  -> GET /api/analysis/types
  -> VideoAnalysisRecorderScreen
       -> selezione video da galleria
       -> POST /api/videos/upload
            -> MediaResource
            -> MediaService
            -> MediaAsset + SupabaseStorageService (com.mvpiq.service)
            -> restituisce storageUrl
       -> VideoAnalysisProcessingScreen
            -> POST /api/analysis/sessions
                 -> VideoAnalysisResource
                 -> VideoAnalysisService.createSession
                 -> VideoAnalysisSession persistita
                 -> VideoAnalysisProcessor.processSessionAsync (chiamata sincrona)
                      -> download video
                      -> VideoAnalysisFrameService.extractFrames (FFmpeg)
                      -> VideoAnalysisFrameService.persistFrames
                      -> VideoAnalysisAIService.analyzeFrames
                           -> ShotAnalysisService.analyzeShot
                                -> tracking palla / ferro / pose / eventi
                                -> traiettorie / metriche / overlay
                           -> VideoAnalysisAIService.saveResult
                      -> elimina oggetto video da Supabase
       -> navigation.replace("VideoResult", sessionId)
            -> route non registrata nello stack root attivo
```

La registrazione da camera non è operativa: il componente segnala che l'API di registrazione di VisionCamera v5 deve ancora essere migrata. Il percorso effettivamente implementato nel recorder è la selezione dalla galleria e l'upload.

### 2.2 Endpoint offline backend

`VideoAnalysisResource` espone `/api/analysis`:
- `GET /types`: restituisce i tipi attivi da `VideoAnalysisTypeRepository`.
- `POST /sessions`: crea la sessione e invoca direttamente il processor.
- `POST /analyze`: seconda via di elaborazione, che scarica, estrae frame e analizza.
- `GET /sessions/{id}/result`: legge il risultato persistito.

Il client mobile corrente usa types, sessions e result. La funzione FE `analyzeVideo()` esiste ma non è stata individuata nel flusso UI esaminato come call-site attivo.

### 2.3 Flusso workout live da preservare

Il percorso live è distinto:
- `WorkoutResource` e `WorkoutService` gestiscono sessioni, eventi tiro, frame batch, calibrazione e `PoseAnalysis`.
- `ShotAnalyticsResource` e `ShotAnalyticsService` leggono `ShotEvent` e `WorkoutSession` per statistiche, zone e shot chart.
- `PoseAnalysis`, `PoseAnalysisRepository`, `PoseAnalysisRequest/Response` sono collegati all'endpoint workout `POST /sessions/{sessionId}/pose-analysis`.
- `WorkoutFrameData` e la relativa migration sono parte del tracking live.

Questi elementi non sono la pipeline offline `ShotAnalysisService` e non vanno rimossi insieme ad essa.

## 3. Grafo backend offline — classi e responsabilità

| Componente | Collegamento verificato | Dipendenze / responsabilità | Stato preliminare |
|---|---|---|---|
| `VideoAnalysisResource` | Espone le 4 route offline | `VideoAnalysisService`, `VideoAnalysisTypeRepository` | Esclusivo offline |
| `VideoAnalysisService` | Crea sessione, chiama processor; contiene anche percorso `analyzeVideo` duplicato e `getResult` | Session/type/result repository, processor, frame service, AI service, JWT, `service.storage.SupabaseStorageService` | Esclusivo offline |
| `VideoAnalysisProcessor` | Chiamato da `createSession` | Session repository, frame service, AI service, storage download/delete | Esclusivo offline |
| `VideoAnalysisFrameService` | Chiamato da processor e `analyzeVideo` | FFmpeg/JavaCV, frame repository, config dimensioni; persiste path temporanei | Esclusivo offline |
| `VideoAnalysisAIService` | Chiamato dopo estrazione frame | Result repository, `ShotAnalysisService` | Esclusivo offline |
| `ShotAnalysisService` | Chiamato dall'AI service per tre tipi basket | Hoop, ball, trajectory, metrics, overlay, pose, stabilization | Orchestratore algoritmico offline |
| `BallTrackingService` | Iniettato da `ShotAnalysisService` | DJL/ONNX `models/yolov5s.onnx`, `KalmanBallFilterDTO`, stabilizzazione | Esclusivo offline nel call graph verificato |
| `PoseTrackingService` | Iniettato da `ShotAnalysisService` e usato da `ShotMetricsService` | DJL/ONNX `models/model.onnx`, keypoints e shooting hand | Esclusivo offline nel call graph verificato |
| `HoopDetectionService` | Iniettato da `ShotAnalysisService` | Analisi immagine/ferro | Esclusivo offline nel call graph verificato |
| `VideoStabilizationService` | Iniettato da `ShotAnalysisService` e `BallTrackingService` | Trasformazioni per frame e punti | Esclusivo offline nel call graph verificato |
| `TrajectoryService` | Iniettato da `ShotAnalysisService` e `ShotMetricsService` | smoothing, filtri, release, arco, fit polinomiale, arco fisico | Algoritmi candidati al recupero; non portare senza validazione |
| `ShotMetricsService` | Iniettato da `ShotAnalysisService` | release/eventi, angoli, arco ideale, velocità, difficoltà, make/miss e qualità | Algoritmi candidati al recupero; unità/soglie da verificare |
| `OverlayDrawerService` | Iniettato da `ShotAnalysisService`; anche campo in `VideoAnalysisFrameService` (non usato nel metodo di estrazione esaminato) | Disegno traiettoria, ferro, palla e pose sui frame | Esclusivo offline nel call graph verificato |
| `ShotContext` | Creato da `ShotAnalysisService` | Stato e trasformazioni frame/pixel/normalizzato/world | Nucleo delle assunzioni dimensionali da validare |
| `KalmanBallFilterDTO` | Istanza locale in `BallTrackingService.trackBallAI` | Predizione a velocità costante e aggiornamento a guadagno fisso 0.6 | Non è il tracking live FE e non è un Kalman classico completo |
| `Candidate`, `Hoop`, `LegendItem`, `PoseMathUtils` | Tipi/helper del package `service.ia` | Ranking detection, geometria ferro, overlay, distanze/angoli | Verificare singoli call-site prima della rimozione |
| `AnalisysType` | VideoAnalysis type, service e AI | Tipi basket e fitness | Enum offline; tipi fitness non implementati dal ramo AI esaminato |

### 3.1 Modelli e librerie

- `models/yolov5s.onnx`: caricato esplicitamente da `BallTrackingService`.
- `models/model.onnx`: caricato esplicitamente da `PoseTrackingService`; il log lo chiama MoveNet, ma il codice carica un ONNX generico. Non è dimostrato che modello e preprocessing siano coerenti con MoveNet.
- `models/basketball.onnx`, `models/yolov8n-pose.onnx`, `models/synset.txt`: presenti nell'albero, ma non è stato trovato un riferimento diretto nei file ispezionati. Non eliminarli finché non è completata la ricerca globale.
- `ffmpeg-platform`: usato direttamente da `VideoAnalysisFrameService`.
- `commons-math3`: usato da fit polinomiale e metriche.
- DJL/ONNX: usati dai servizi di tracking e pose; `ShotDetectionService` è un ulteriore servizio DJL distinto.
- Dipendenze TensorFlow nel `pom.xml`: presenza verificata, ma utilizzo effettivo non certificato in questa mappatura.

## 4. Problemi tecnici del flusso offline emersi dall'ispezione

Questi punti non sono modifiche da applicare ora: sono evidenze da considerare prima del porting o della rimozione.

1. **Il processor non è asincrono nel codice esaminato.** Il metodo si chiama `processSessionAsync`, ma è invocato direttamente da `createSession` e non dichiara `@Asynchronous`, executor, `CompletionStage` o altro meccanismo di dispatch. L'elaborazione viene quindi eseguita nella chiamata che crea la sessione, non è dimostrato un job asincrono.
2. **Il processing viene duplicato.** `createSession` usa `VideoAnalysisProcessor`; `POST /analyze` esegue un secondo percorso in `VideoAnalysisService.analyzeVideo`, con download, frame extraction e AI.
3. **Il video caricato viene cancellato dal processor.** Il file uploadato è un `MediaAsset` creato da `MediaService`; dopo l'analisi `VideoAnalysisProcessor` chiama `deleteVideo` sullo storage. La riga `MediaAsset` non viene eliminata nello stesso percorso: può restare un riferimento a un oggetto storage non più presente. Anche `analyzeVideo` tenta la cancellazione in `finally`.
4. **I file temporanei non hanno cleanup completo nel processor.** Il processor non elimina il file video temporaneo né la directory `frames-{sessionId}`. `VideoAnalysisService.analyzeVideo` elimina il video temporaneo, ma non la directory dei frame.
5. **I frame persistiti puntano al filesystem temporaneo.** `VideoAnalysisFrame.frameUrl` riceve `File.getAbsolutePath()`; non è un URL persistente e non è dimostrato che i frame vengano caricati nel bucket `analysis-frames`.
6. **Risultato AI e persistenza non combaciano.** `ShotAnalysisService.buildJson` produce `errors` e `suggestions`; `VideoAnalysisAIService.saveResult` legge invece `positions` per valorizzare `detectedErrors` e non copia `suggestions`. Il DTO risultato può quindi perdere gli errori e i suggerimenti prodotti dall'analisi.
7. **Metriche dettagliate non esposte dal result DTO.** Il JSON del servizio include metriche annidate, ma `AnalysisResultDTO` espone solo sessionId, score, detectedErrors e suggestions.
8. **Configurazione e tipo analisi non sono allineati.** `VideoAnalysisType.framesToExtract` è presente nel modello, ma l'estrazione usa `mvpiq.hoop.search-frames`; max durata/dimensione non risultano applicati nel percorso di creazione esaminato. Il ramo AI gestisce solo i tre tipi basket; i tipi fitness nell'enum non sono implementati.
9. **Overlay e frame extraction.** `VideoAnalysisFrameService` inietta `OverlayDrawerService`, ma il campo non viene usato nel metodo di estrazione; l'overlay è invece disegnato dentro `ShotAnalysisService`.
10. **Gestione casi insufficienti fragile.** Se il tracking restituisce una lista vuota, il flusso successivo di `detectShotEvents` può tentare di accedere all'indice 0. Inoltre `TrajectoryService.fitTrajectory` può restituire null; i chiamanti devono gestire esplicitamente il caso prima di usare i coefficienti.
11. **Autorizzazione e ownership da verificare.** `VideoAnalysisResource` non dichiara direttamente `@Authenticated`/ruoli come `WorkoutResource`; `getResult` cerca la sessione per ID senza un controllo di ownership nel metodo esaminato. Va verificata la sicurezza globale prima di esporre o rimuovere queste route.

## 5. Coordinate e metriche: motivi per non portare ancora il codice

### 5.1 Coordinate

`ShotContext` mescola più convenzioni:
- `normToPixel` e `pixelToNorm` applicano un fattore di aspect ratio alla coordinata Y.
- `normToWorld` calcola invece pixel da coordinate normalizzate senza lo stesso fattore di aspect ratio.
- `initScale` stima i metri per pixel da un diametro ferro assunto pari a 0,45 m.
- `normToWorld` assume altezza ferro 3,05 m e inverte l'asse Y.
- `TrajectoryService.buildRealPhysicsArc` usa la posizione world, la distanza orizzontale, gravità 9,81 m/s² e una ricerca discreta di angolo/velocità.

Queste formule non sono ancora dimensionalmente certificate tra loro. In particolare il fattore aspect ratio e il passaggio da pixel a metri devono essere confrontati con coordinate note e immagini reali prima di portare l'algoritmo.

### 5.2 Metriche

- Il fit quadratico è eseguito su coordinate normalizzate.
- La velocità calcolata come distanza normalizzata divisa per secondi ha unità normalizzate/s, non m/s.
- La lunghezza traiettoria e la deviazione dall'arco ideale sono in unità normalizzate.
- `evaluateShotQuality` confronta `arcHeight` con 80 e `trajectoryDeviation` con 40/15, mentre i commenti e i calcoli definiscono queste quantità in scala normalizzata. Le soglie risultano quindi incompatibili con le unità dichiarate.
- Le soglie angolari sono in gradi; vanno validate separatamente.
- `calculateShotDifficulty` combina distanza normalizzata, velocità normalizzata e altezza arco normalizzata con coefficienti empirici: non è una metrica fisica certificata.

Decisione: recuperare le formule come materiale di studio, non come implementazione pronta da copiare. Ogni metrica dovrà avere unità, coordinate, input e test sintetici dichiarati.

## 6. Elementi da preservare perché condivisi o appartenenti al workout

| Componente | Evidenza | Decisione |
|---|---|---|
| `MediaAsset` / `MediaAssetRepository` | `PlayerCvService.addHighlight` crea o recupera MediaAsset per i contenuti CV/highlight | **Preservare** |
| `MediaService` / `MediaResource` | Upload video crea MediaAsset; l'asset può poi essere referenziato dal CV tramite mediaId | **Preservare e separare il ruolo upload generico dal processing offline** |
| `com.mvpiq.service.SupabaseStorageService` | Usato da `MediaService` per video e da `PlayerResource` per immagini profilo | **Preservare** |
| `com.mvpiq.service.storage.SupabaseStorageService` | Importato da `VideoAnalysisService` e `VideoAnalysisProcessor` per download/delete dell'input offline | Candidato alla rimozione solo dopo ricerca globale |
| `PoseAnalysis` e `PoseAnalysisRepository` | Usati da `WorkoutService` e `WorkoutResource` | **Preservare** |
| `ShotEvent`, `WorkoutSession`, `WorkoutFrameData` | Base dati e API del workout e analytics | **Preservare** |
| `ShotAnalyticsResource` / `ShotAnalyticsService` | Analytics derivate dagli eventi workout | **Preservare** |
| `V20260517__workout_ai_tracking.sql` | Crea `workout_frame_data` e `pose_analysis` | **Preservare** |

Attenzione: esistono due classi con lo stesso nome semplice `SupabaseStorageService`, in package diversi. Non devono essere confuse.

## 7. Frontend: call-site e mismatch verificati

Repository mobile, branch `Validation-1.0`:
- `DynamicTabNavigator` associa `video_analysis` a `VideoAnalysisHomeScreen`.
- `AppNavigator` registra `video_analysis`, `VideoRecorder` e `VideoProcessing`, ma non registra `VideoResult`.
- `TrainingNavigator` registra `VideoResult`, ma non risulta montato nel grafo root verificato.
- `VideoAnalysisProcessingScreen` esegue `createSession` e poi `navigation.replace("VideoResult")`: il target non è disponibile nello stack root attivo.
- `VideoAnalysisRecorderScreen` usa upload galleria; il record camera mostra un avviso di migrazione VisionCamera v5 non completata.
- `videoUpload.api.ts` invia `POST /videos/upload` e restituisce `response.data.storageUrl`.
- `videoAnalysis.api.ts` chiama types, sessions, analyze e result. `analyzeVideo()` è definita ma non è stata trovata nel flusso UI esaminato.
- `VideoAnalysisResultScreen` usa `useAnalysisResult`, ma la schermata non è raggiungibile tramite la route root attualmente registrata.
- Il client invia a `POST /analysis/analyze` anche `videoUrl` e `analysisType`, mentre `VideoAnalysisRequestDTO` backend dichiara solo `sessionId`. Mismatch non operativo nel flusso UI osservato perché la funzione non è chiamata.
- Il tipo FE `VideoAnalysisSession` non coincide completamente con `AnalysisSessionResponseDTO` backend; il flusso corrente usa soprattutto `id` e `status`.
- `src/features/workouts/hooks/useVideoRecording.ts` è un hook distinto relativo alla registrazione durante il workout; i metodi start/stop sono ancora stub con warning di migrazione VisionCamera v5 e non chiamano `/videos/upload` o `/analysis/*`. Va preservato/valutato separatamente, non assimilato al vecchio recorder offline.

Il prefisso `/api` è aggiunto da `apiClient`, quindi i path FE `/analysis/...` e `/videos/upload` corrispondono rispettivamente a `/api/analysis/...` e `/api/videos/upload`.

## 8. Persistenza e migrazioni

- Le entità offline sono `VideoAnalysisType`, `VideoAnalysisSession`, `VideoAnalysisFrame`, `VideoAnalysisResult` e i relativi repository.
- Nell'albero delle migration versionate del repository non è stata trovata una migration che crei le tabelle `video_analysis_types`, `video_analysis_sessions`, `video_analysis_frames` o `video_analysis_results`.
- `application.properties` dichiara Hibernate `database.generation=validate`; `import.sql` è vuoto/commentato. Non è quindi dimostrato dal repository come siano state create le tabelle offline negli ambienti remoti.
- Le migration versionate includono invece tabelle workout come `workout_frame_data` e `pose_analysis`: non sono parte delle tabelle offline.
- `MediaAsset` è condiviso con CV/highlight. La tabella remota public.media_assets è stata ispezionata in Neon: 23 record; tutti hanno storage_provider=SUPABASE, storage_bucket e storage_path NULL. Il contenuto degli URL non è stato riportato né ispezionato.
- Il database Neon WillPlayIQ / branch production è stato ispezionato in sola lettura il 21/12/2026. Tabelle, conteggi, FK, indici e trigger sono documentati nella sezione 13. Restano non verificati bucket/oggetti/policy Supabase e retention storage.

**Blocco prima di qualsiasi DROP:** identificare lo schema reale e i dati delle quattro tabelle offline; verificare FK e consumer; produrre backup e piano reversibile. Nessuna migration distruttiva è autorizzata in questa fase.

## 9. Candidati da approfondire — non autorizzati alla rimozione

- `VideoAnalysisResource`, `VideoAnalysisService`, `VideoAnalysisProcessor`, `VideoAnalysisFrameService`, `VideoAnalysisAIService`.
- Entità, repository e DTO `VideoAnalysis*`, `AnalysisResultDTO`, `AnalysisSessionResponseDTO`, `CreateAnalysisSessionRequestDTO`, `VideoAnalysisRequestDTO`, `AnalisysType`.
- Package `service.ia`: `ShotAnalysisService`, `TrajectoryService`, `ShotMetricsService`, `BallTrackingService`, `PoseTrackingService`, `HoopDetectionService`, `OverlayDrawerService`, `VideoStabilizationService`, helper e DTO associati.
- `KalmanBallFilterDTO`, `ShotFrameAnalysisDTO`, `ParabolaDTO`: verificare tutte le referenze prima di classificarli come orfani.
- `ShotDetectionService`: servizio DJL separato, non trovato nel flusso `VideoAnalysisResource`/workout esaminato; caller esterni o injection in altri file da escludere.
- Modelli ONNX, dipendenze Maven, proprietà di configurazione e bucket storage.

## 10. Verifiche ancora necessarie per chiudere la Fase 0

1. Scansione ricorsiva completa dei contenuti del branch `Validation-1.0` nei due repository. Gli alberi Git sono stati letti, ma non è disponibile un clone locale e GitHub Code Search REST considera soltanto il branch predefinito; questa verifica resta aperta.
2. Completamento della ricerca di riferimenti indiretti a `MediaAsset`, `MediaResource`, `MediaService` e storage nel codice non ancora ispezionato, nei test, negli script e nei consumer esterni.
3. Ispezione read-only Neon completata sul progetto WillPlayIQ (branch production); ispezione Supabase di bucket, oggetti e policy ancora bloccata: progetto MVPIQ risulta INACTIVE e non è stato riattivato.
4. Verifica di consumer esterni e deployment: app mobile distribuite, dashboard, API gateway, job e chiamate di terze parti. I repository web e infra individuati sono vuoti e non documentano questi componenti.
5. Esecuzione di smoke test e test d'integrazione sul flusso attuale prima di disconnettere o rimuovere schermate/API.
6. Backup e strategia di rollback prima di qualsiasi modifica DB o storage.

## 11. Esito delle quattro verifiche richieste

| Verifica | Esito | Evidenza / limite |
|---|---|---|
| 1. Riferimenti globali nei repository | **Parziale** | Alberi Git completi letti (backend 311 file; mobile 1.450 file); ispezione mirata dei percorsi offline, media, CV, workout, navigation e upload. Non è stata possibile una scansione locale ricorsiva di tutti i contenuti; GitHub Code Search non indicizza il branch Validation-1.0. |
| 2. Consumer di MediaAsset, MediaResource, MediaService e storage | **Mappatura principale verificata** | MediaAsset/Repository sono collegati a MediaService e CV highlights; MediaResource espone upload/list video; storage generico serve anche le immagini profilo. Nessuna di queste componenti va rimossa con l'offline. Resta da certificare l'assenza di ulteriori riferimenti in tutto il codice e nei client esterni. |
| 3. Database remoto, FK, dati e policy | **Neon verificato; Supabase storage bloccato** | Neon WillPlayIQ contiene le tabelle offline e dati storici; schema, FK, conteggi, indici e trigger verificati in sola lettura. Il progetto Supabase MVPIQ è INACTIVE: bucket, oggetti e policy non verificati. |
| 4. Consumer esterni | **Parziale** | Ricerca repository dell'owner ha restituito mobile, backend, web e infra. I repository web e infra sono vuoti; nessun altro codice client disponibile. Non sono verificati servizi o client esterni/non versionati né versioni già distribuite. |

### 11.1 Mappatura MediaAsset e storage

La ricognizione puntuale conferma: `MediaService.uploadVideo()` crea un record `MediaAsset`; `MediaResource` espone `GET /api/videos/{athleteId}` e `POST /api/videos/upload`; `PlayerCvService.addHighlight()` crea un MediaAsset per URL esterni oppure collega un `mediaId` esistente; `PlayerCvHighlight` mantiene la relazione con `MediaAsset`; `PlayerResource` usa il servizio storage generico per le immagini profilo. Il mobile contiene `videoUpload.api.ts` soltanto nella feature videoAnalysis; il hook workout `useVideoRecording.ts` è uno stub separato e non effettua upload.

Le proprietà backend dichiarano i bucket `videos`, `analysis-frames` e `profile-images`. La pipeline frame esaminata salva `frame.getAbsolutePath()` in `VideoAnalysisFrame.frameUrl`; non è stato trovato in quel percorso un upload al bucket `analysis-frames`. Il bucket e i suoi oggetti non sono stati interrogati.

## 12. Decisioni provvisorie

- Preservare integralmente workout live, analytics basate su `ShotEvent`, `PoseAnalysis` e tracking FE.
- Preservare `MediaAsset`, repository, CV/highlight e storage generico; non cancellare `MediaResource` come effetto collaterale della dismissione offline.
- Trattare la pipeline `VideoAnalysis*` come candidata alla dismissione, subordinata alla disconnessione FE e alla verifica dei consumer esterni/dati.
- Trattare gli algoritmi di parabola e metriche come materiale da validare e selezionare, non come codice pronto per il porting.
- Non portare il `KalmanBallFilterDTO` come sostituto del tracking live.
- Nessuna modifica applicativa, migrazione o cancellazione eseguita. La Fase 0 non può essere dichiarata conclusa finché non vengono completate la scansione locale globale, l'ispezione read-only di Neon/Supabase e la verifica dei consumer esterni effettivamente in uso.


## 13. Verifica read-only del database Neon — 21 dicembre 2026

### 13.1 Identificazione dell'ambiente

- Progetto Neon: **WillPlayIQ**, ID small-thunder-05886554, regione aws-eu-west-2, PostgreSQL 17.
- Branch interrogato: **production**, ID br-tiny-bird-abfq3ih2, database neondb.
- La struttura e i dati corrispondono al dominio MVPiQ Hoops (tabelle workout, shot events, CV, media e video analysis); il progetto è quindi stato identificato come database pertinente alla ricognizione.
- Il branch risultava archiviato nell'elenco iniziale; la lettura del catalogo lo ha portato allo stato ready. Neon può riattivare un compute durante un'ispezione read-only: verificare il consumo dopo l'attività. Nessuna query DDL/DML è stata eseguita.

### 13.2 Tabelle offline effettivamente presenti

Le seguenti tabelle esistono nello schema public: video_analysis_types, video_analysis_sessions, video_analysis_frames, video_analysis_results e analysis_job (tabella aggiuntiva collegata alla pipeline).

Conteggi rilevati con sole query COUNT(*):

| Tabella | Righe |
|---|---:|
| video_analysis_types | 5 |
| video_analysis_sessions | 31 |
| video_analysis_frames | 1.345 |
| video_analysis_results | 26 |
| analysis_job | 0 |

I 5 tipi configurati includono tre tipi basket attivi (tiro libero, tiro da metà campo, tiro da tre) e due tipi fitness non attivi.

### 13.3 Stato dei dati e incoerenze

- Tutte le 31 sessioni risultano nello stato UPLOADED.
- Nessuna sessione ha processed_at valorizzato; nessuna ha error_message valorizzato o retry_count > 0.
- Sono tuttavia presenti 26 risultati associati a 26 sessioni distinte e 1.345 frame distribuiti su tutte le 31 sessioni.
- Non risultano righe in analysis_job.
- Tutti i 1.345 frame_url contengono backslash e non sono URL HTTP(S), URI file: o path Unix assoluti: sono riferimenti con formato Windows/backslash. Non è stato letto il contenuto dei singoli path.
- Questa combinazione (sessioni sempre UPLOADED, senza timestamp di processing, ma con risultati persistiti) è un'anomalia di coerenza da approfondire prima di qualsiasi strategia di retention o cancellazione. Non dimostra da sola se il processing sia avvenuto in un ambiente diverso o se lo stato non sia stato aggiornato.

### 13.4 Schema, relazioni e preservazione workout/media

- video_analysis_sessions.analysis_type_id riferisce video_analysis_types(id).
- video_analysis_frames.session_id e video_analysis_results.session_id riferiscono video_analysis_sessions(id) con ON DELETE CASCADE.
- analysis_job.session_id riferisce video_analysis_sessions(id) con ON DELETE CASCADE.
- Non è presente una FK dichiarata da video_analysis_sessions.user_id a users.
- media_assets contiene 23 righe: 3 exercise_demo, 4 highlight, 16 user_upload. Tutte hanno storage_provider=SUPABASE; tutte hanno storage_bucket e storage_path NULL. I campi storage_url sono valorizzati. Non è stata interrogata la destinazione effettiva degli URL.
- media_assets è referenziata anche da exercises, messages, official_feed_items e player_cv_highlights. La FK da player_cv_highlights.media_id usa ON DELETE CASCADE; quindi cancellare media assets avrebbe effetti su CV/highlight oltre che sul dominio media.
- Le tabelle workout workout_sessions, workout_frame_data, shot_events e pose_analysis esistono separatamente. Le relative FK collegano frame e shot agli oggetti workout. Non devono essere confuse con le tabelle offline.
- È stato trovato un trigger applicativo solo su workout_sessions nel gruppo di tabelle ispezionato; nessun trigger non interno sulle tabelle offline, media_assets o tabelle workout rimanenti.

### 13.5 Supabase Storage — verifica ancora bloccata

- Progetto Supabase identificato: robmir77's Project MVPIQ, ref gnjwgcronnnzxokmuqlw, regione eu-north-1.
- Lo stato restituito dal provider è INACTIVE.
- Non è stata eseguita alcuna riattivazione; bucket, oggetti, policy, dimensioni e retention non sono quindi ancora verificati.
- La configurazione backend dichiara i bucket videos, analysis-frames e profile-images; questa dichiarazione non prova che i bucket esistano oggi né che siano vuoti.
- Per completare la verifica serve autorizzazione esplicita a riattivare il progetto Supabase, operazione che può comportare consumo/costi del servizio.

### 13.6 Decisione aggiornata

La verifica del database Neon è completata per schema, conteggi, FK, indici, vincoli e trigger del perimetro esaminato. La F0-03 resta **parzialmente aperta** fino all'ispezione dello storage Supabase. I dati storici non sono vuoti: le tabelle offline contengono 31 sessioni, 1.345 frame e 26 risultati. Non eseguire DROP, DELETE, UPDATE, migrazioni o pulizie degli oggetti. Prima occorrono backup, chiarimento dell'anomalia di stato e verifica di bucket/path.


## 14. Deployment backend Render e consumer esterni — aggiornamento 21 dicembre 2026

- Servizio Render confermato dall'utente: `mvpiq-hoops-backend-1`, URL https://mvpiq-hoops-backend-1.onrender.com/.
- L'utente ha modificato il branch di build da `main` a `Validation-1.0`.
- La dashboard mostra il deployment più recente completato (indicatore verde), trigger `Branch updated`, durata 3m 39s e commit `1ccac670d4bc3eed6c48cb12883d132c8f44cfcd`, messaggio `docs: record Render deployment for external consumer audit`.
- Lo SHA completo fornito dall'utente coincide con il commit del repository backend su `Validation-1.0`. Il deployment risulta quindi associato al branch di lavoro e al commit atteso.
- Il precedente errore DNS/accessibilità del runtime web non dimostrava un disservizio Render; la dashboard costituisce evidenza diretta del deployment completato.
- Render è un ambiente operativo da includere nella mappa dei consumer e delle dipendenze. Non sono stati verificati con questo solo dato la salute runtime di tutte le route, il DB effettivamente collegato, i worker/cron, i log di accesso o gli altri consumer.
- Prima di dismettere endpoint offline, verificare nei log Render l'utilizzo recente delle route `/api/analysis/*` e `/api/videos/*`, distinguendo le route offline da quelle media condivise con MediaResource. Non rimuovere MediaResource o upload generico.
- Verificare inoltre il base URL nelle build mobile distribuite e negli eventuali client esterni. Non copiare segreti o valori sensibili delle variabili d'ambiente nella documentazione.
- Stato F0-04: **parziale**. Branch e commit del deployment verificati tramite dashboard e SHA; consumer esterni e dipendenze operative runtime ancora da verificare. Nessuna chiamata applicativa, modifica al servizio, al DB o alle variabili d'ambiente è stata eseguita.


## 15. Prima ricognizione ricorsiva dell'albero Git backend

- Branch: `Validation-1.0`; head consultato: `de59ff30e75720c8272e323d4783e5e64d6f5fa2`.
- L'albero Git ricorsivo non troncato contiene 311 file tracciati.
- È presente il percorso `src/main/resources/privateKey.pem`. Il solo nome non consente di stabilire se contenga una chiave privata attiva, una chiave di test o materiale non più utilizzato. Non è stato aperto né riportato il contenuto. Prima di qualunque pulizia va verificata la natura del file, il suo uso nella configurazione e l'eventuale esposizione; se fosse una chiave reale, la sola rimozione dal branch non sarebbe sufficiente a revocarla.
- Questa tranche enumera i percorsi Git, ma non costituisce ancora una scansione ricorsiva completa dei contenuti e dei riferimenti. Non autorizza cancellazioni.

### Chiarimento sul file privateKey.pem e configurazione

La verifica dei file di configurazione ha individuato in `application.properties` il riferimento `smallrye.jwt.sign.key.location=privateKey.pem`; il file `src/main/resources/privateKey.pem` non è quindi classificabile come residuo obsoleto sulla sola base del nome. Il `.gitignore` backend non contiene una regola `*.pem` e il file risulta tracciato nell'albero Git. La natura e la validità della chiave non sono state esaminate né il contenuto è stato riportato. Trattare il caso come verifica di sicurezza separata e prioritaria: accertare se sia una chiave reale/attiva, dove sia usata nei deployment e se sia stata esposta; se necessario, ruotare/revocare la chiave e spostare la configurazione su secret/env. Non cancellare il file isolatamente: potrebbe interrompere la firma JWT. Anche le proprietà applicative contengono riferimenti a configurazione Supabase sensibile, già censiti nel finding SEC-001; non riprodurre valori nei report.


### BACKLOG — Verifica e gestione della chiave JWT privata

- Elemento: `src/main/resources/privateKey.pem`.
- Decisione dell'utente: **non cancellare né spostare il file in questa fase**; mantenerlo dov'è e inserirlo nel backlog.
- Motivazione tecnica già rilevata: `application.properties` contiene il riferimento `smallrye.jwt.sign.key.location=privateKey.pem`; una rimozione isolata potrebbe interrompere la firma JWT.
- Attività futura: verificare se la chiave è reale/attiva o solo di test, quali ambienti la utilizzano, se è stata esposta nella cronologia Git e se la configurazione Render usa lo stesso materiale. Definire poi un piano controllato di rotazione/revoca e migrazione verso secret/env, con test di login e verifica dei token prima di qualsiasi rimozione.
- Stato: **BACKLOG — DEFERRED**. Nessuna modifica al file, alla configurazione JWT o ai segreti è stata eseguita.




## 16. Aggiornamento — dipendenze indirette e migrazione workout (21 dicembre 2026)

### 16.1 Consumer backend da disaccoppiare prima della rimozione

La ricerca statica eseguita localmente dall'utente sul branch `Validation-1.0` ha restituito, tra gli altri, questi riferimenti:
- `AchievementService`: usa `VideoAnalysisSessionRepository.countByUserId` per `hasVideoAnalysis`/`getVideoAnalysisCount`.
- `RankingCalculationService`: usa `VideoAnalysisSessionRepository.findByUserId`.
- `SubscriptionResource` e `SubscriptionService`: espongono/gestiscono limiti relativi a video analysis.
- `NotificationService`: contiene `sendVideoAnalysisCompletedNotification`; la ricerca fornita non ha individuato un chiamante.
- `ShotDetectionService`: la ricerca fornita ha restituito la sola dichiarazione della classe; resta candidato orfano, non classificato come eliminabile finché non sono esclusi reflection, CDI, test, configurazione e consumer esterni.

Questi riferimenti ampliano la mappa: non basta rimuovere `VideoAnalysisResource` e i servizi di processing. Prima della rimozione di `VideoAnalysisSessionRepository`/entità occorre decidere come trattare achievement, ranking e limiti subscription; verificare se la notifica è invocata indirettamente. Non modificare i contratti di subscription senza decisione funzionale.

### 16.2 Migrazione camera workout non tracciata

L'utente ha fornito il contenuto del file locale `src/main/resources/db/migration/V20261111__add_camera_position_to_workout_sessions.sql`. La migrazione:
- aggiunge `workout_sessions.camera_position VARCHAR(10)` nullable;
- aggiunge `workout_sessions.camera_device_id VARCHAR(255)` nullable;
- aggiunge il CHECK `chk_workout_sessions_camera_position`, consentendo NULL, `back` e `front`.

Il file si trova in una directory locale non tracciata da Git (`?? src/main/resources/db/`) e non va incluso nella pulizia dell'analisi offline: riguarda la configurazione fisica della camera del workout.

Una query read-only sul database Neon WillPlayIQ, branch `production`, database `neondb`, ha confermato entrambe le colonne con tipi, lunghezze e nullabilità previste, e il vincolo CHECK corrispondente. Non rieseguire la migration: il vincolo SQL non è dichiarato `IF NOT EXISTS`, e lo schema è già presente. La verifica non prova quale processo abbia applicato la migration né che il database usato da Render coincida con il Neon interrogato.

**Decisione:** preservare il file come migration workout; prima di aggiungerlo al branch verificare stato Git completo, convenzione/versionamento migration e provenienza. Nessuna migration è stata eseguita e nessun dato/schema è stato modificato.

### 16.3 Stato della verifica

Evidenze: output PowerShell fornito dall'utente e query read-only Neon. Non sono stati eseguiti test runtime, modifiche applicative, DDL/DML o cancellazioni. La mappa dipendenze offline resta in fase di audit e non autorizza rimozioni automatiche.


## Stato aggiornato — 21 dicembre 2026

Il frontend mobile ha rimosso la feature offline `videoAnalysis` e non chiama più il backend `/api/analysis`. La pipeline REST e i relativi servizi, modelli e repository backend sono però ancora presenti in `Validation-1.0`: la loro cancellazione non è inclusa in questo aggiornamento documentale. Prima di rimuoverli, mantenere la separazione fra pipeline offline e algoritmi di parabola/metriche che potrebbero essere recuperati per il workout live FE. Non rimuovere `MediaResource`, storage generico, registrazione workout o CV/highlights.


## Dismissione pipeline di analisi video offline — 21 dicembre 2026

La pipeline backend legacy di analisi video offline è stata rimossa dal codice applicativo su `Validation-1.0`.

Rimossi:
- risorsa REST `/api/analysis` e relativi endpoint di tipi, creazione sessione, analisi e recupero risultato;
- orchestrazione `VideoAnalysisService` / `VideoAnalysisProcessor`, elaborazione AI e estrazione frame;
- entità e repository dedicati a sessioni, risultati, frame e tipologie di analisi;
- DTO esclusivi della vecchia API e servizio storage dedicato al download/cancellazione dei video di analisi;
- endpoint e DTO dei limiti subscription per `video-analysis`;
- criteri e nuove definizioni dei badge `VIDEO_ANALYSIS_FIRST` / `VIDEO_ANALYSIS_TEN`;
- contributo delle sessioni offline al calcolo ranking.

Preservati intenzionalmente:
- upload e consultazione media generici (`MediaResource`, `MediaService`, `VideoUploadFormDTO` e storage generico);
- registrazione video del workout e flussi live;
- algoritmi e componenti riutilizzabili di tracking palla, rilevamento ferro, traiettoria e metriche nel package `service/ia`, inclusi `ShotAnalysisService`, `BallTrackingService`, `TrajectoryService` e `ShotMetricsService`. Sono mantenuti come materiale tecnico da rifattorizzare/portare nel workout, non come API offline attiva.

Database:
- nessuna tabella, riga, badge già persistito o dato è stato eliminato;
- le tabelle legacy `video_analysis_*` restano nel database fino a una migrazione separata, dopo aver verificato quale database/branch è collegato a Render;
- eventuali badge legacy già presenti restano nei dati ma non vengono più generati né valutati dal servizio.

Verifiche:
- il commit rimuove i riferimenti Java diretti alle entità/repository eliminate;
- compilazione e test backend devono essere confermati dalla CI prima di considerare completata la verifica;
- nessuna build Render o smoke test runtime è dichiarato da questo intervento.
