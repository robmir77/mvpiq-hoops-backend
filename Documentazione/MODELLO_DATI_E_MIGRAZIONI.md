# Modello dati e migrazioni — Backend

**Branch di riferimento:** `Validation-1.0`  
**Fonte:** entità JPA e migration SQL versionate nel repository.  
**Limite:** non è stata interrogata una copia del database remoto; il documento descrive il modello dichiarato dal codice, non certifica lo schema effettivamente distribuito.

## 1. Struttura del modello

Le entità sono in `src/main/java/com/mvpiq/model/`, i repository in `src/main/java/com/mvpiq/repositories/` e le migration SQL in `src/main/java/com/mvpiq/migration/`.

I domini principali individuati sono:
- identità e autorizzazioni: `User`, `Player`, `Role`, `UserRoleAssignment`, `RolePermission`;
- workout e tracking: `WorkoutSession`, `ShotEvent`, `CourtCalibration`, `WorkoutFrameData`, `PoseAnalysis`;
- profilo atleta e scouting: `PlayerCv`, `PlayerCvHighlight`, `PlayerCvTeam`, `PlayerPosition`, `PositionMetadata`, `ScoutSavedFilter`, `Ranking`;
- trainer: `TrainerFollows`, `TrainerFeedback`;
- contenuti e media: `MediaAsset`, `Exercise`, `TrainingProgram`, `TrainingSession`;
- interazione: `Conversation`, `ConversationParticipant`, `Message`, `Notification`, `DeviceToken`, `Event`, `EventLocation`, `EventParticipant`;
- diario, obiettivi e gamification: `JournalEntry`, checklist, `AthleteGoal`, `AthleteBadge`, `AthletePoints`, `Badge`;
- analisi video legacy: `VideoAnalysisSession`, `VideoAnalysisFrame`, `VideoAnalysisResult`, `VideoAnalysisType`.

Questo elenco è un inventario per dominio, non un ER diagram completo. Relazioni, cardinalità, vincoli e indici vanno ricavati dalle annotazioni JPA e dalle query repository.

## 2. Modello workout

### 2.1 WorkoutSession

Tabella `workout_sessions`. Collega un giocatore a una sessione e conserva:
- modalità camera e tipo di campo;
- inizio/fine e stato sessione;
- contatori tiri;
- configurazione camera (posizione, device, risoluzione e FPS);
- configurazione dei modelli/delegate YOLO e MoveNet;
- note, distanza media, workout score;
- configurazione calibrazione serializzata.

La relazione con `ShotEvent` è uno-a-molti. La sessione usa `sessionStatus` come stringa; nel sorgente è inizializzata a `ACTIVE`, con commento che elenca `ACTIVE`, `COMPLETED`, `PAUSED`.

### 2.2 ShotEvent

Tabella `shot_events`, collegata a `WorkoutSession`. Contiene risultato del tiro, timestamp, coordinate campo, distanza, angolo/velocità/altezza arco, timestamp video, confidence, tracking, clip video, zona e tempo di rilascio.

L'enum `ShotResult` nel modello dichiara `MADE`, `MISS`, `BLOCKED`, `AIRBALL`.

- `trackingData` è una stringa mappata a colonna SQL `text`.
- `rawPoseFrames` è una lista di `RawPoseFrame` serializzata dal converter `RawPoseFrameConverter` e mappata a colonna `text`.
- `createdAt` è inizializzato nel modello.

### 2.3 CourtCalibration

Tabella `court_calibrations`, collegata a `WorkoutSession`. Conserva coordinate del ferro e dei riferimenti di campo, matrice omografica, dimensioni del campo, confidence e timestamp.

La matrice è una `List<Double>` mappata con `JdbcTypeCode(SqlTypes.JSON)` su `jsonb`.

### 2.4 WorkoutFrameData e PoseAnalysis

`WorkoutFrameData` è collegata a `WorkoutSession` e contiene timestamp frame, coordinate/confidence palla e ferro, mappe JSON per pose e traiettoria, componenti velocità e flag tiro rilevato.

`PoseAnalysis` è collegata a `ShotEvent` e conserva valori numerici di angoli articolari, altezza/angolo/velocità rilascio, smoothness, follow-through e balance score.

## 3. JSON e tipi SQL

Le annotazioni JPA mostrano più strategie:
- mappe `poseData` e `trajectoryData` in `WorkoutFrameData`: JSONB;
- `homographyMatrix` in `CourtCalibration`: JSONB;
- `calibrationData` in `WorkoutSession`: stringa Java con mapping JSON;
- `trackingData` e `rawPoseFrames` in `ShotEvent`: testo SQL, con converter dedicato per raw pose.

Non assumere che un campo JSON lato client corrisponda sempre a una colonna JSONB. Per i contratti API consultare [DTO e contratti workout](DTO_E_CONTRATTI_WORKOUT.md).

## 4. Migrazioni versionate

Nel branch sono presenti le seguenti migration SQL:

| File | Modifica dichiarata |
|---|---|
| `V20260517__workout_ai_tracking.sql` | Crea `workout_frame_data` e `pose_analysis`, con foreign key e indici |
| `V20260830__tracking_data_text.sql` | Converte `shot_events.tracking_data` da JSONB a TEXT |
| `V20261012__court_dimensions.sql` | Aggiunge `court_width` e `court_height` a `court_calibrations` |
| `V20261012__vision_config_fields.sql` | Aggiunge FPS, risoluzione camera e configurazione modelli/delegate a `workout_sessions` |
| `V20261013__raw_pose_frames.sql` | Aggiunge `raw_pose_frames` inizialmente come JSONB a `shot_events` |
| `V20261013__raw_pose_frames_text.sql` | Converte `raw_pose_frames` da JSONB a TEXT |
| `V20261013__trainer_feedbacks.sql` | Crea `trainer_feedbacks` con riferimenti trainer/player e indici |

Le due migration del 13 ottobre sono entrambe necessarie per comprendere il tipo finale di `raw_pose_frames`: la prima crea JSONB, la seconda lo converte a TEXT. Il mapping attuale dell'entità `ShotEvent` è coerente con TEXT e converter.

## 5. Dominio VideoAnalysis legacy

Il branch contiene ancora entità e repository:
- `VideoAnalysisSession`
- `VideoAnalysisFrame`
- `VideoAnalysisResult`
- `VideoAnalysisType`

Sono collegati al vecchio flusso di elaborazione video/offline. La decisione di prodotto è rimuovere integralmente l'analisi offline del tiro backend, ma questo documento non autorizza la cancellazione delle tabelle o delle migration.

Prima di una rimozione occorre verificare:
- riferimenti da altre entità e servizi;
- dati già presenti nel database e necessità di retention/migrazione;
- storage e file video/frame;
- query e job asincroni;
- API e client mobile ancora collegati;
- effetti di una migration di rimozione su ambienti già aggiornati.

Non cancellare o riscrivere migration storiche già applicate: l'eventuale dismissione dello schema deve essere pianificata con una nuova migration e una strategia compatibile con i database esistenti.

## 6. Verifiche ancora aperte

- Confrontare tutte le entità con tutte le migration, non solo quelle elencate sopra.
- Verificare vincoli, indici, nullable e default contro lo schema effettivo.
- Verificare la strategia di schema management per ogni profilo.
- Ricostruire l'ER diagram completo e validare cardinalità.
- Verificare eventuali discrepanze tra DTO, entità e payload mobile.
- Pianificare separatamente la dismissione del dominio `VideoAnalysis*`.

