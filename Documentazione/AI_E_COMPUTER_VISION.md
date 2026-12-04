# AI e Computer Vision — Backend

**Branch di riferimento:** `Validation-1.0`  
**Stato:** ricognizione della pipeline legacy e dei servizi presenti. Non descrive una pipeline workout live end-to-end verificata.

## 1. Distinzione fondamentale

Nel backend convivono due aree da non confondere:

1. **Workout:** gestione sessioni, persistenza eventi tiro, frame, calibrazione, pose analysis e statistiche tramite `WorkoutResource` e `WorkoutService`.
2. **Analisi video offline legacy:** elaborazione di una lista di frame/file tramite `VideoAnalysis*` e servizi AI dedicati, fino a `ShotAnalysisService`.

La vecchia documentazione descriveva YOLOv5, Kalman, MoveNet, shot detection, made/miss, parabola e omografia come un'unica pipeline. La call-chain verificata collega invece tali componenti al flusso di analisi video/offline. Non si deve affermare che siano la pipeline attiva del workout mobile.

## 2. Call-chain analisi offline verificata

I sorgenti esaminati mostrano questo collegamento:

```
VideoAnalysisResource
  → VideoAnalysisService
    → VideoAnalysisProcessor
      → VideoAnalysisFrameService
      → VideoAnalysisAIService
        → ShotAnalysisService
          → tracking / hoop / pose / trajectory / metrics / overlay
```

Evidenze:
- `VideoAnalysisResource` espone `/api/analysis/types`, `/sessions`, `/analyze` e `/sessions/{id}/result`.
- `VideoAnalysisService` coordina sessione, processor, frame service e AI service.
- `VideoAnalysisProcessor` recupera la sessione e coordina il processamento.
- `VideoAnalysisAIService.analyzeFrames()` invoca `ShotAnalysisService.analyzeShot(frames, analysisType)`.
- `ShotAnalysisService.analyzeShot()` costruisce `ShotContext`, esegue tracking palla, rilevamento ferro, scala, pose, eventi tiro, distanza, traiettorie, metriche, make/miss e overlay.

La call-chain sopra è quella del sistema offline. La sua presenza non autorizza a riutilizzare indiscriminatamente servizi e modelli nel workout.

## 3. Tracking palla legacy

`BallTrackingService`:
- inizializza un predictor DJL con modello ONNX indicato dal percorso `models/yolov5s.onnx`;
- usa il translator YOLOv5 di DJL;
- elabora frame/file e seleziona candidati palla;
- usa `KalmanBallFilterDTO` per predizione e aggiornamento;
- dipende da `VideoStabilizationService`.

`KalmanBallFilterDTO` mantiene x/y/vx/vy. `predict()` aggiunge la velocità alla posizione; `update()` applica un guadagno fisso (0.6) alla misura e aggiorna la velocità dalla differenza fra posizione aggiornata e precedente. Nel codice esaminato non è presente un modello matriciale completo con covarianza e rumore.

Il mobile ha già `BallTrackingEngine`, con dt reale, guadagni adattivi, gating outlier e TTL. Il filtro backend non va copiato nel workout.

## 4. Pose tracking legacy

`PoseTrackingService` usa DJL con un modello ONNX indicato dal percorso `models/model.onnx`, un `Predictor` e `NDManager`. Elabora una lista di frame e restituisce `PoseFrameDTO`.

Il nome del file e la presenza di dipendenze AI non bastano a dimostrare quale architettura di rete sia stata esportata o quale variante di MoveNet sia effettivamente caricata. Prima di descriverlo come MoveNet, verificare il file modello reale, input/output, preprocessing, coordinate e keypoint.

La vecchia affermazione che i landmark pose sono usati nella fase di caricamento del tiro va mantenuta solo dopo aver verificato il percorso completo dei dati e i relativi call-site.

## 5. Traiettoria: algoritmi presenti

### 5.1 Estrazione arco osservato

`TrajectoryService.extractFlightArc()`:
- richiede almeno tre punti palla e un ferro;
- converte i punti normalizzati in punti geometrici;
- parte dal release frame;
- individua l'apice come minimo della coordinata Y;
- raccoglie i punti fino a quando, dopo l'apice, la palla supera la quota del ferro più un margine.

`clampReleaseFrame()` e la logica di stabilizzazione del release frame vanno esaminate insieme al detector prima di trasferire il comportamento.

### 5.2 Fit polinomiale

`TrajectoryService.fitTrajectory()` usa `PolynomialCurveFitter.create(2)` di Apache Commons Math per adattare un polinomio di secondo grado ai punti di `flightArcNorm`.

Il fit è eseguito su coordinate normalizzate. Non equivale automaticamente a una traiettoria fisica in metri. Il metodo può restituire `null` quando i punti sono insufficienti o il fit fallisce; i chiamanti devono gestire questo caso.

### 5.3 Arco fisico

`TrajectoryService.buildRealPhysicsArc()`:
- verifica prima `ShotContext.isPhysicallyValid()`;
- converte il release point in coordinate world;
- usa gravità 9.81 m/s²;
- ricerca in modo discreto un angolo iniziale fra 35° e 65° e una velocità iniziale fra 5 e 14 m/s;
- sceglie la coppia con errore verticale minore rispetto al punto target;
- genera 30 campioni della traiettoria.

È un algoritmo di ricerca parametrica basato su un modello balistico semplificato, non una misura diretta della velocità reale della palla. Le ipotesi e le coordinate usate devono essere validate numericamente prima di riutilizzarlo.

## 6. ShotContext e conversioni

`ShotContext` raccoglie frame, FPS, dimensioni, trasformazioni, detection palla/ferro, pose, release frame, archi e metriche.

Le conversioni osservate includono:
- scala derivata dal diametro del ferro, assumendo 0.45 m;
- altezza del ferro assunta pari a 3.05 m in `normToWorld()`;
- conversione normalizzato→pixel con `frameWidth`, `frameHeight` e aspect ratio;
- conversione pixel→metri tramite `metersPerPixel`;
- coordinate world con origine al centro del ferro e asse Y invertito.

**Punto critico da validare:** `normToPixel()` applica un fattore di aspect ratio alla coordinata Y, mentre `normToWorld()` usa direttamente `frameHeight` per Y. Queste trasformazioni non vanno assunte coerenti senza test geometrici con input noti. Anche la scala del ferro, l'orientamento degli assi e la distanza orizzontale richiedono test dimensionali.

## 7. Metriche di tiro legacy

`ShotMetricsService` contiene calcoli per:
- distanza normalizzata release-ferro;
- angolo di rilascio derivato dalla derivata del fit;
- angolo di ingresso;
- altezza arco rispetto al release point;
- errore medio del fit e qualità derivata;
- velocità normalizzata stimata da punti e FPS;
- lunghezza del percorso normalizzata;
- difficoltà del tiro;
- costruzione di un arco ideale;
- valutazione make/miss e qualità.

Le formule sono presenti nel codice, ma non sono certificate da test numerici di accuratezza. Alcuni valori sono dichiarati normalizzati (0–1) mentre altre funzioni applicano soglie o interpretazioni che devono essere ricontrollate. La semantica e le unità dei campi DTO vanno verificate prima di esporli nel workout.

## 8. Cosa può essere recuperato per il workout

Da valutare, non trasferire automaticamente:
- estrazione temporale dell'arco osservato;
- stabilizzazione del release frame;
- individuazione dell'apice;
- fit polinomiale per angolo e deviazione;
- arco ideale e metriche di qualità;
- modello balistico per confronto, solo dopo validazione dimensionale.

Da non trasferire:
- il vecchio `KalmanBallFilterDTO` come sostituto del tracking mobile;
- la pipeline offline completa;
- assunzioni di coordinate o soglie non verificate;
- dipendenze DJL/ONNX e processamento file nel percorso live mobile senza proof of concept e requisiti espliciti.

## 9. Piano di validazione algoritmica

Prima di qualsiasi porting:
1. fissare convenzioni coordinate (origine, assi, orientamento, normalizzazione);
2. fissare unità e timestamp/FPS;
3. costruire casi sintetici con parabole note e punti rumorosi;
4. verificare release, apice, entry, fit e velocità con tolleranze definite;
5. confrontare l'output con dati di riferimento e video annotati;
6. gestire esplicitamente dati insufficienti, occlusioni e outlier;
7. implementare test unitari nel mobile prima dell'integrazione nel workout;
8. mantenere separato il tracking live esistente durante la sperimentazione.

## 10. Decisione di prodotto e rimozione legacy

L'analisi offline del tiro backend è stata dichiarata obsoleta e deve essere eliminata integralmente, ma solo dopo aver recuperato e valutato gli algoritmi utili e aver pianificato una rimozione coordinata.

La rimozione deve includere una verifica di:
- Resource e API mobile `src/features/videoAnalysis`;
- servizi, modelli e repository `VideoAnalysis*`;
- servizi AI condivisi o esclusivi;
- migration e dati già persistiti;
- file modello e configurazioni;
- storage, upload e job;
- test e dipendenze Maven.

Non cancellare componenti condivisi con il workout o con altri domini senza una mappa completa dei chiamanti.

