# DTO e contratti — Workout

**Branch di riferimento:** `Validation-1.0`  
**Ambito:** request/response del dominio workout esposte da `WorkoutResource`.  
**Stato:** prima ricognizione dei DTO e delle firme Resource; il confronto completo con tutti i call-site mobile è ancora aperto.

## 1. Regole generali

`WorkoutResource`:
- ha base path `/api/workouts`;
- dichiara `@Consumes(application/json)` e `@Produces(application/json)`;
- dichiara `@Authenticated` a livello di classe;
- applica `@RolesAllowed({"PLAYER", "TRAINER"})` ai metodi workout;
- usa `userId` come query parameter in numerose operazioni.

Le firme e gli status code descritti qui derivano dalla Resource. Per i dettagli di autorizzazione effettiva, ownership, validazione e comportamento del service occorre leggere anche i metodi di `WorkoutService`.

## 2. Sessioni workout

### POST `/api/workouts/sessions?userId={uuid}`

- Request: `WorkoutSessionRequest`
- Response: `WorkoutSessionResponse`
- Status: `201 Created`
- La Resource applica `@Valid` al body.

Campi di `WorkoutSessionRequest`:
- `cameraMode`, `courtType`;
- `calibrationData` (stringa);
- `fps`, `cameraResolutionWidth`, `cameraResolutionHeight`;
- `cameraPosition` (vincolo regex `back|front`);
- `cameraDeviceId`;
- `poseResolution`, `yoloModelId`, `moveNetModelId`;
- `yoloDelegate`, `poseDelegate`.

Il DTO contiene anche una classe annidata `CalibrationData` con coordinate e `homographyMatrix` di tipo stringa. Non confonderla con il DTO usato dall'endpoint dedicato di calibrazione, descritto più avanti.

### GET `/api/workouts/sessions/{sessionId}?userId={uuid}`

Restituisce il risultato del service per la sessione. La Resource non applica una conversione esplicita a un DTO in questo metodo.

### GET `/api/workouts/sessions?userId={uuid}`

Restituisce la lista delle sessioni del giocatore.

### POST `/api/workouts/sessions/{sessionId}/end?userId={uuid}`

Restituisce `WorkoutSessionResponse`.

### POST `/api/workouts/sessions/{sessionId}/pause?userId={uuid}`

### POST `/api/workouts/sessions/{sessionId}/resume?userId={uuid}`

I due metodi restituiscono il risultato di `workoutService.getSession()`; la Resource non forza esplicitamente `WorkoutSessionResponse` in questi metodi.

### GET `/api/workouts/sessions/active-session?userId={uuid}`

Restituisce il risultato di `workoutService.getActiveSession()`. Il path `/sessions/active` è indicato nel commento sorgente come precedente e non è il path attuale.

### DELETE `/api/workouts/sessions/{sessionId}?userId={uuid}`

Restituisce `204 No Content`.

## 3. Eventi tiro

### POST `/api/workouts/sessions/{sessionId}/shots?userId={uuid}`

- Request: `ShotEventRequest`
- Response: `ShotEventResponse`
- Status: `201 Created`
- Body validato con `@Valid`.

Campi request:
- `timestampMs`;
- `shotResult`;
- `courtX`, `courtY`, `distanceFromHoop`;
- `releaseAngle`, `releaseVelocity`, `shotArcHeight`;
- `videoTimestampMs`, `detectionConfidence`;
- `trackingData`, `videoClipPath`;
- `rawPoseFrames` (lista di `RawPoseFrame`).

`RawPoseFrame` contiene `timestampMs`, lista `keypoints` e `coordinateSpace`. Ogni keypoint contiene `name`, `x`, `y`, `confidence`.

### GET `/api/workouts/sessions/{sessionId}/shots?userId={uuid}`

Restituisce una lista di `ShotEventResponse`. La response include i campi dell'evento, `rawPoseFrames` e `createdAt`.

Non è dichiarata in `WorkoutResource` una route `POST /sessions/{sessionId}/shots/batch`.

## 4. Calibrazione

### POST `/api/workouts/sessions/{sessionId}/calibration?userId={uuid}`

- Request: `CalibrationRequest`
- Response: `WorkoutSessionResponse`
- Status: `201 Created`
- Body validato con `@Valid`.

Campi di `CalibrationRequest`:
- `hoopCenterX`, `hoopCenterY` (entrambi `@NotNull`);
- coordinate opzionali `freeThrowLine*`, `threePointLineTop*`, `threePointLineLeft*`, `threePointLineRight*`;
- `baselineX/Y`, `sidelineLeftX/Y`, `sidelineRightX/Y`;
- `homographyMatrix` (`List<Double>`);
- `courtWidth`, `courtHeight`, `calibrationConfidence`.

### GET `/api/workouts/sessions/{sessionId}/calibration?userId={uuid}`

Restituisce `CalibrationResponse`, che include identificativo, coordinate, matrice omografica, dimensioni del campo, confidence e timestamp di creazione/aggiornamento.

**Attenzione:** la matrice omografica del DTO dedicato è `List<Double>`; la classe annidata `WorkoutSessionRequest.CalibrationData` dichiara invece `homographyMatrix` come `String`. Sono due strutture diverse e non vanno documentate come un unico formato.

## 5. Frame data

### POST `/api/workouts/sessions/{sessionId}/frames?userId={uuid}`

- Request: `FrameDataRequest`
- Response: `FrameDataResponse`
- Status: `201 Created`.

Campi request:
- `frameTimestamp`;
- `ballX`, `ballY`, `ballConfidence`;
- `hoopX`, `hoopY`, `hoopConfidence`;
- `poseData`, `trajectoryData` (mappe `String, Object`);
- `ballVelocityX`, `ballVelocityY`;
- `shotDetected`.

### POST `/api/workouts/sessions/{sessionId}/frames/batch?userId={uuid}`

- Request: `FrameDataBatchRequest`, contenente `frames: List<FrameDataRequest>`;
- Response: `204 No Content`.

Questa route riguarda batch di frame, non batch di eventi tiro.

## 6. Pose analysis

### POST `/api/workouts/sessions/{sessionId}/pose-analysis?userId={uuid}`

- Request: `PoseAnalysisRequest`;
- Response: `PoseAnalysisResponse`;
- Status: `201 Created`.

Il DTO contiene `shotEventId` e valori `BigDecimal` per angoli di gomito, ginocchio, spalla e polso, altezza/angolo/velocità di rilascio, smoothness, follow-through e balance score.

## 7. Statistiche realtime

### GET `/api/workouts/sessions/{sessionId}/realtime-stats?userId={uuid}`

Response: `RealtimeStatsResponse`, con:
- `sessionId`, `shotCount`, `fieldGoalPercentage`, `shotStreak`;
- `releaseAngleAvg`, `releaseVelocityAvg`;
- `heatZones`;
- `recentShots` (posizione, risultato, timestamp);
- `sessionDuration`.

## 8. Questioni aperte di compatibilità

1. Confrontare i tipi e i nomi dei campi con i tipi TypeScript e i payload effettivamente inviati dal mobile.
2. Verificare unità e coordinate per `courtX/Y`, coordinate calibrazione, velocità e timestamp.
3. Verificare se il mobile usa `CalibrationRequest` dedicato o serializza i dati dentro `WorkoutSessionRequest.calibrationData`.
4. Verificare la coerenza dei response effettivi nei metodi pause/resume/get-session/active-session, alcuni dei quali restituiscono direttamente il valore del service.
5. Verificare l'ownership di `userId` e sessionId nel service, oltre al ruolo dichiarato.
6. Verificare se `PoseAnalysisRequest` è realmente usato dal client e se i campi sono calcolati nel mobile o inseriti da altre sorgenti.

## 9. Sorgenti consultati

- `resource/WorkoutResource.java`
- `dto/WorkoutSessionRequest.java`
- `dto/WorkoutSessionResponse.java`
- `dto/ShotEventRequest.java`
- `dto/ShotEventResponse.java`
- `dto/RawPoseFrame.java`
- `dto/CalibrationRequest.java`
- `dto/CalibrationResponse.java`
- `dto/FrameDataRequest.java`
- `dto/FrameDataBatchRequest.java`
- `dto/FrameDataResponse.java`
- `dto/PoseAnalysisRequest.java`
- `dto/PoseAnalysisResponse.java`
- `dto/RealtimeStatsResponse.java`
