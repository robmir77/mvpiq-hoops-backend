# API REST — Backend

**Branch di riferimento:** `Validation-1.0`  
**Fonte:** annotazioni JAX-RS delle classi `*Resource` presenti in `src/main/java/com/mvpiq/resource`.  
**Stato:** inventario delle route dichiarate; non è ancora una specifica completa dei payload o dei permessi.

## 1. Come leggere il catalogo

- I percorsi riportati sono quelli risultanti dalla composizione di `@Path` a livello di classe e di metodo.
- Le route senza `/api` sono indicate così come dichiarate.
- Il catalogo descrive l'esposizione nel codice, non dimostra che un client le invochi o che il flusso sia stato verificato in produzione.
- Request, response, query parameter, status code, validazioni e autorizzazioni devono essere completati nel documento DTO/contratti e verificati sulle singole Resource.
- Gli endpoint legacy di analisi video sono elencati separatamente e non vanno confusi con il workout live.

## 2. Autenticazione e account

| Metodo | Percorso | Resource |
|---|---|---|
| POST | `/api/auth/register` | `AuthResource` |
| POST | `/api/auth/login` | `AuthResource` |
| POST | `/api/auth/logout` | `AuthResource` |
| GET | `/api/users/me/{userId}` | `UserResource` |
| GET | `/api/users/search` | `UserResource` |
| GET | `/api/users/online` | `UserResource` |
| GET | `/api/athletes` | `AtletaResource` |
| GET | `/api/athlet/{id}` | `AtletaResource` |
| GET | `/api/athlet/user/{userId}` | `AtletaResource` |
| PUT | `/api/athlet/{id}` | `AtletaResource` |
| POST | `/api/athlet/{id}/profile-image` | `AtletaResource` |
| POST | `/api/athlet/{id}/profile-image` | `AtletaResource` |
| GET | `/api/players/{playerId}` | `PlayerResource` |
| PUT | `/api/players/{playerId}` | `PlayerResource` |
| PUT | `/api/players/{playerId}/profile-image` | `PlayerResource` |
| PUT | `/api/players/{playerId}/profile-image` | `PlayerResource` |

Le route di immagine sono dichiarate con lo stesso path e devono essere descritte distinguendo i metodi/firme e i media type effettivi prima di generare client o esempi.

## 3. Workout, tracking e statistiche

| Metodo | Percorso | Resource |
|---|---|---|
| POST | `/api/workouts/sessions` | `WorkoutResource` |
| GET | `/api/workouts/sessions/{sessionId}` | `WorkoutResource` |
| GET | `/api/workouts/sessions` | `WorkoutResource` |
| DELETE | `/api/workouts/sessions/{sessionId}` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/end` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/pause` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/resume` | `WorkoutResource` |
| GET | `/api/workouts/sessions/{sessionId}/shots` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/shots` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/calibration` | `WorkoutResource` |
| GET | `/api/workouts/sessions/{sessionId}/calibration` | `WorkoutResource` |
| GET | `/api/workouts/sessions/active-session` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/frames` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/frames/batch` | `WorkoutResource` |
| POST | `/api/workouts/sessions/{sessionId}/pose-analysis` | `WorkoutResource` |
| GET | `/api/workouts/sessions/{sessionId}/realtime-stats` | `WorkoutResource` |
| GET | `/api/workouts/player/analytics/career-stats` | `PlayerAnalyticsResource` |
| GET | `/api/workouts/{sessionId}/analytics/shot-chart` | `ShotAnalyticsResource` |
| GET | `/api/workouts/{sessionId}/analytics/stats` | `ShotAnalyticsResource` |
| GET | `/api/workouts/{sessionId}/analytics/zones` | `ShotAnalyticsResource` |
| GET | `/api/workouts/{sessionId}/analytics/hot-zones` | `ShotAnalyticsResource` |
| GET | `/api/workouts/{sessionId}/analytics/cold-zones` | `ShotAnalyticsResource` |
| GET | `/api/workouts/{sessionId}/analytics/career-stats` | `ShotAnalyticsResource` |

**Nota sui path:** il codice di `WorkoutResource` espone `/sessions/active-session`; un commento indica che il path precedente era `/sessions/active`. Non usare il path precedente nei nuovi client.

**Nota sul batch:** il backend espone `POST /sessions/{sessionId}/frames/batch`. Non è la stessa route di `POST /sessions/{sessionId}/shots/batch`; quest'ultima non compare in `WorkoutResource`.

## 4. Analisi video legacy

| Metodo | Percorso | Resource |
|---|---|---|
| GET | `/api/analysis/types` | `VideoAnalysisResource` |
| POST | `/api/analysis/sessions` | `VideoAnalysisResource` |
| POST | `/api/analysis/analyze` | `VideoAnalysisResource` |
| GET | `/api/analysis/sessions/{id}/result` | `VideoAnalysisResource` |

Queste route appartengono al sistema legacy di analisi video/offline. È stata presa la decisione di eliminare integralmente l'analisi offline del tiro backend, dopo aver recuperato e valutato gli algoritmi utili e aver pianificato la dismissione coordinata della feature mobile. Finché la rimozione non è stata eseguita, le route sono ancora presenti nel branch. Non vanno presentate come parte della pipeline workout live.

## 5. Allenatori, CV e scouting

| Metodo | Percorso | Resource |
|---|---|---|
| POST | `/api/trainer/follow` | `TrainerResource` |
| DELETE | `/api/trainer/follow` | `TrainerResource` |
| GET | `/api/trainer/follows/{trainerId}` | `TrainerResource` |
| GET | `/api/trainer/followers/{playerId}` | `TrainerResource` |
| GET | `/api/trainer/follow/check` | `TrainerResource` |
| GET | `/api/trainer/stats/{trainerId}` | `TrainerResource` |
| GET | `/api/trainer/players/{trainerId}/progress` | `TrainerResource` |
| GET | `/api/trainer/players/{playerId}/details` | `TrainerResource` |
| POST | `/api/trainer/feedback` | `TrainerResource` |
| GET | `/api/trainer/follow-count/{trainerId}` | `TrainerResource` |
| GET | `/api/trainer/follower-count/{playerId}` | `TrainerResource` |
| GET | `/api/players/{playerId}/cv` | `PlayerCvResource` |
| GET | `/api/players/{playerId}/cv/pdf` | `PlayerCvResource` |
| PUT | `/api/players/{playerId}/cv` | `PlayerCvResource` |
| POST | `/api/players/{playerId}/cv/share` | `PlayerCvResource` |
| DELETE | `/api/players/{playerId}/cv/share` | `PlayerCvResource` |
| GET | `/api/players/{playerId}/cv/highlights` | `PlayerCvResource` |
| POST | `/api/players/{playerId}/cv/highlights` | `PlayerCvResource` |
| DELETE | `/api/players/{playerId}/cv/highlights/{highlightId}` | `PlayerCvResource` |
| GET | `/public/cv/{token}` | `PublicCvResource` |
| GET | `/public/cv/{token}/view` | `PublicCvResource` |
| GET | `/public/cv/{token}/pdf` | `PublicCvResource` |
| POST | `/api/scout/filters` | `ScoutResource` |
| PUT | `/api/scout/filters/{id}` | `ScoutResource` |
| DELETE | `/api/scout/filters/{id}` | `ScoutResource` |
| GET | `/api/scout/filters/{id}` | `ScoutResource` |
| GET | `/api/scout/filters/scout/{scoutId}` | `ScoutResource` |
| GET | `/api/scout/filters/search` | `ScoutResource` |
| POST | `/api/scout/search` | `ScoutResource` |
| GET | `/api/scout/rankings` | `ScoutResource` |
| GET | `/api/scout/players/{playerId}/profile` | `ScoutResource` |

## 6. Altri domini applicativi

| Metodo | Percorso | Resource |
|---|---|---|
| GET | `/api/events` | `EventResource` |
| GET | `/api/events/{eventId}` | `EventResource` |
| GET | `/api/events/user/{userId}` | `EventResource` |
| GET | `/api/events/participant/{userId}` | `EventResource` |
| POST | `/api/events` | `EventResource` |
| PUT | `/api/events/{eventId}` | `EventResource` |
| DELETE | `/api/events/{eventId}` | `EventResource` |
| POST | `/api/events/{eventId}/join` | `EventResource` |
| DELETE | `/api/events/{eventId}/leave` | `EventResource` |
| POST | `/api/events/{eventId}/invite` | `EventResource` |
| PUT | `/api/events/{eventId}/rsvp` | `EventResource` |
| GET | `/api/events/{eventId}/participants` | `EventResource` |
| GET | `/api/event-locations` | `EventResource` |
| POST | `/api/event-locations` | `EventResource` |
| GET | `/api/conversations/{id}` | `ConversationResource` |
| GET | `/api/videos/{athleteId}` | `MediaResource` |
| POST | `/api/videos/upload` | `MediaResource` |
| POST | `/api/conversations/{id}/messages` | `ConversationResource` |
| GET | `/api/conversations/{id}/messages` | `ConversationResource` |
| GET | `/api/conversations/{id}/participants` | `ConversationResource` |
| GET | `/api/conversations/user/{userId}` | `ConversationResource` |
| PUT | `/api/conversations/{id}/read` | `ConversationResource` |
| POST | `/api/conversations/{id}/participants` | `ConversationResource` |
| DELETE | `/api/conversations/{id}/participants/{userId}` | `ConversationResource` |
| POST | `/api/conversations` | `ConversationResource` |
| GET | `/api/messages/{userId}` | `MessageResource` |
| POST | `/api/message` | `MessageResource` |
| GET | `/api/players/{playerId}/journal` | `JournalResource` |
| GET | `/api/players/{playerId}/journal/{entryId}` | `JournalResource` |
| POST | `/api/players/{playerId}/journal` | `JournalResource` |
| DELETE | `/api/players/{playerId}/journal/{entryId}` | `JournalResource` |
| PUT | `/api/players/{playerId}/journal/{entryId}` | `JournalResource` |
| POST | `/api/exercises` | `ExerciseResource` |
| PUT | `/api/exercises/{id}` | `ExerciseResource` |
| DELETE | `/api/exercises/{id}` | `ExerciseResource` |
| GET | `/api/exercises/{id}` | `ExerciseResource` |
| GET | `/api/exercises/owner/{ownerId}` | `ExerciseResource` |
| GET | `/api/exercises/public` | `ExerciseResource` |
| GET | `/api/exercises/category/{category}` | `ExerciseResource` |
| GET | `/api/exercises/difficulty/{difficulty}` | `ExerciseResource` |
| GET | `/api/exercises/search` | `ExerciseResource` |
| GET | `/api/exercises/media-type/{mediaType}` | `ExerciseResource` |
| GET | `/api/checklist-templates` | `ChecklistTemplateResource` |
| GET | `/api/checklist-templates/all` | `ChecklistTemplateResource` |
| GET | `/api/checklist-templates/{id}` | `ChecklistTemplateResource` |
| POST | `/api/checklist-templates` | `ChecklistTemplateResource` |
| PUT | `/api/checklist-templates/{id}` | `ChecklistTemplateResource` |
| DELETE | `/api/checklist-templates/{id}` | `ChecklistTemplateResource` |
| GET | `/api/checklist-templates/dynamic-options` | `ChecklistTemplateResource` |
| GET | `/api/goals/{athleteId}` | `GoalResource` |
| POST | `/api/goals/{athleteId}` | `GoalResource` |
| PUT | `/api/goals/{goalId}` | `GoalResource` |
| DELETE | `/api/goals/{goalId}` | `GoalResource` |
| GET | `/api/players/{playerId}/gamification/badges` | `GamificationResource` |
| GET | `/api/players/{playerId}/gamification/streak` | `GamificationResource` |
| GET | `/api/players/{playerId}/gamification/weekly-stats` | `GamificationResource` |
| GET | `/api/players/{playerId}/gamification/monthly-stats` | `GamificationResource` |
| GET | `/api/players/{playerId}/gamification/progress-summary` | `GamificationResource` |
| GET | `/api/players/{playerId}/gamification/goals/{goalId}/progress` | `GamificationResource` |
| POST | `/api/players/{playerId}/gamification/achievements/check` | `GamificationResource` |
| POST | `/api/players/{playerId}/gamification/badges/{badgeId}/award` | `GamificationResource` |
| POST | `/api/players/{playerId}/gamification/daily-progress` | `GamificationResource` |
| PUT | `/api/players/{playerId}/gamification/goals/{goalId}/progress` | `GamificationResource` |
| POST | `/api/players/{playerId}/gamification/points/update` | `GamificationResource` |
| POST | `/api/players/{playerId}/gamification/achievements/initialize` | `GamificationResource` |
| GET | `/api/training/programs` | `TrainingResource` |
| GET | `/api/training/sessions/{userId}` | `TrainingResource` |
| GET | `/api/training/stats/{userId}` | `TrainingResource` |
| POST | `/api/ai/training-programs/generate` | `AiTrainingResource` |
| GET | `/api/ai/training-programs/{athleteId}` | `AiTrainingResource` |
| GET | `/api/ai/training-programs/program/{programId}` | `AiTrainingResource` |
| POST | `/api/ai/training-programs/{programId}/regenerate` | `AiTrainingResource` |
| GET | `/api/ai/training-programs/status/{programId}` | `AiTrainingResource` |
| GET | `/api/ranking/global` | `RankingResource` |
| GET | `/api/ranking/{role}` | `RankingResource` |
| GET | `/api/positions` | `PositionMetadataResource` |
| GET | `/api/navigation/sections` | `NavigationResource` |
| GET | `/api/navigation/sections/{sectionId}/access` | `NavigationResource` |
| GET | `/api/navigation/sections/all` | `NavigationResource` |
| GET | `/api/users/{userId}/subscription` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/premium` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/scout-access` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/creator-access` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/plan` | `SubscriptionResource` |
| POST | `/api/users/{userId}/subscription/upgrade-premium` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/features/{feature}` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/video-upload-limits` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/video-analysis-limits` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/can-create-official-content` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/can-access-analytics` | `SubscriptionResource` |
| GET | `/api/users/{userId}/subscription/can-use-advanced-filters` | `SubscriptionResource` |
| POST | `/api/device-tokens/register` | `DeviceTokenResource` |
| GET | `/api/device-tokens/user/{userId}` | `DeviceTokenResource` |
| PUT | `/api/device-tokens/deactivate` | `DeviceTokenResource` |
| PUT | `/api/device-tokens/user/{userId}/deactivate-all` | `DeviceTokenResource` |
| PUT | `/api/device-tokens/device/{deviceId}/deactivate` | `DeviceTokenResource` |
| DELETE | `/api/device-tokens/cleanup` | `DeviceTokenResource` |
| GET | `/api/notifications/user/{userId}` | `NotificationResource` |
| GET | `/api/notifications/user/{userId}/unread-count` | `NotificationResource` |
| PUT | `/api/notifications/{notificationId}/read` | `NotificationResource` |
| PUT | `/api/notifications/user/{userId}/read-all` | `NotificationResource` |
| DELETE | `/api/notifications/user/{userId}` | `NotificationResource` |
| POST | `/api/notifications/test/{userId}` | `NotificationResource` |
| GET | `/mvpiq` | `GreetingResource` |
| GET | `/health` | `HealthResource` |

## 7. Route da verificare prima di dichiarare il contratto completo

- Alcune Resource hanno più metodi sullo stesso path, ad esempio upload immagini; per completare il contratto occorre includere `@Consumes`, `@Produces`, parametri e firme.
- `AtletaResource` e `PlayerResource` espongono superfici in parte sovrapposte (`/athlet/*` e `/players/*`): il loro uso effettivo dal mobile va mappato.
- `AuthResource` espone register, login e logout; in questa Resource non compare `POST /api/auth/refresh`. Verificare eventuali provider o filtri prima di concludere che non esista altrove.
- `WorkoutResource` espone `/frames/batch` e singolo `/shots`; non è stato trovato in questa Resource un endpoint `/shots/batch`.
- I percorsi del catalogo devono essere confrontati con le chiamate effettive del mobile, inclusi prefissi applicati da `apiClient`.

## 8. Riferimenti

- Resource: `src/main/java/com/mvpiq/resource/`
- DTO: `src/main/java/com/mvpiq/dto/`
- Configurazione OpenAPI: `pom.xml` e configurazione Quarkus
- Verifiche API mobile/backend: registro `Documentazione/REGISTRO_VERIFICHE_E_INTERVENTI.md` nel repository mobile
