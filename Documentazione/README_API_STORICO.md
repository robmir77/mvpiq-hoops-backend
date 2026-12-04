> **Archivio storico — non usare come riferimento API corrente.**  
> Copia conservativa del README precedente alla riorganizzazione. Conservata per non perdere esempi request/response e note che non sono ancora stati migrati nei documenti canonici. Le route e i payload devono essere verificati contro i sorgenti prima del riuso.

# mvpiq

This project uses Quarkus, the Supersonic Subatomic Java Framework.

If you want to learn more about Quarkus, please visit its website: https://quarkus.io/ .

## Running the application in dev mode

You can run your application in dev mode that enables live coding using:
```shell script
./mvnw compile quarkus:dev
```

> **_NOTE:_**  Quarkus now ships with a Dev UI, which is available in dev mode only at http://localhost:8080/q/dev/.

## Packaging and running the application

The application can be packaged using:
```shell script
./mvnw package
```
It produces the `quarkus-run.jar` file in the `target/quarkus-app/` directory.
Be aware that it’s not an _über-jar_ as the dependencies are copied into the `target/quarkus-app/lib/` directory.

The application is now runnable using `java -jar target/quarkus-app/quarkus-run.jar`.

If you want to build an _über-jar_, execute the following command:
```shell script
./mvnw package -Dquarkus.package.type=uber-jar
```

The application, packaged as an _über-jar_, is now runnable using `java -jar target/*-runner.jar`.

## Creating a native executable

You can create a native executable using: 
```shell script
./mvnw package -Pnative
```

Or, if you don't have GraalVM installed, you can run the native executable build in a container using: 
```shell script
./mvnw package -Pnative -Dquarkus.native.container-build=true
```

You can then execute your native executable with: `./target/mvpiq-1.0.0-SNAPSHOT-runner`

If you want to learn more about building native executables, please consult https://quarkus.io/guides/maven-tooling.

## Related Guides

- Hibernate ORM with Panache ([guide](https://quarkus.io/guides/hibernate-orm-panache)): Simplify your persistence code for Hibernate ORM via the active record or the repository pattern
- RESTEasy Classic JSON-B ([guide](https://quarkus.io/guides/rest-json)): JSON-B serialization support for RESTEasy Classic
- Security JPA ([guide](https://quarkus.io/guides/security-getting-started)): Secure your applications with username/password stored in a database via Jakarta Persistence
- SmallRye OpenAPI ([guide](https://quarkus.io/guides/openapi-swaggerui)): Document your REST APIs with OpenAPI - comes with Swagger UI
- RESTEasy Classic ([guide](https://quarkus.io/guides/resteasy)): REST endpoint framework implementing Jakarta REST and more

## Provided Code

### Hibernate ORM

Create your first JPA entity

[Related guide section...](https://quarkus.io/guides/hibernate-orm)

[Related Hibernate with Panache section...](https://quarkus.io/guides/hibernate-orm-panache)


### RESTEasy JAX-RS

Easily start your RESTful Web Services

[Related guide section...](https://quarkus.io/guides/getting-started#the-jax-rs-resources)

---

## API Documentation

Base URL: `/api`

All APIs use JSON format (`application/json`) unless otherwise specified.

### 1. Authentication

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/auth/register` | Register new user |
| `POST` | `/api/auth/login` | User login |
| `POST` | `/api/auth/logout` | User logout |

### 2. Users

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/users/me/{userId}` | Get current user data |
| `GET` | `/api/users/online?minutesAgo={n}` | Get online users (admin only) |

### 3. Player Profiles

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/player-profiles?userId={id}` | Create player profile |
| `PUT` | `/api/player-profiles/{id}` | Update profile |
| `GET` | `/api/player-profiles/{id}` | Get profile by ID |
| `GET` | `/api/player-profiles/user/{userId}` | Get profile by user ID |
| `PUT` | `/api/player-profiles/user/{userId}` | Update profile by user ID |
| `DELETE` | `/api/player-profiles/{id}` | Delete profile |
| `GET` | `/api/player-profiles/country/{country}` | Filter by country |
| `GET` | `/api/player-profiles/level/{level}` | Filter by level |
| `GET` | `/api/player-profiles/position/{position}` | Filter by position |
| `GET` | `/api/player-profiles/age-range?minAge={n}&maxAge={n}` | Filter by age range |
| `GET` | `/api/player-profiles/public` | Get public profiles |
| `POST` | `/api/player-profiles/search` | Advanced search with filters |
| `GET` | `/api/player-profiles/{id}/stats` | Player statistics |
| `GET` | `/api/player-profiles/{id}/rankings` | Player rankings |

**Athlete Resource:**
- `GET /api/athletes` - Get all athletes
- `GET /api/athlet/{id}` - Get profile by ID
- `GET /api/athlet/user/{userId}` - Get profile by user ID
- `PUT /api/athlet/{id}` - Update profile

**Player CV:**
- `GET /api/players/{playerId}/cv` - Get CV
- `PUT /api/players/{playerId}/cv` - Update CV

### 4. Trainer

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/trainer/follow` | Follow a player |
| `DELETE` | `/api/trainer/follow?trainerId={id}&playerId={id}` | Unfollow player |
| `GET` | `/api/trainer/follows/{trainerId}` | List followed players |
| `GET` | `/api/trainer/followers/{playerId}` | List followers |
| `GET` | `/api/trainer/follow/check` | Check if following |
| `GET` | `/api/trainer/stats/{trainerId}` | Trainer statistics |
| `GET` | `/api/trainer/players/{trainerId}/progress` | Players progress |
| `GET` | `/api/trainer/players/{playerId}/details` | Player details for trainer |
| `POST` | `/api/trainer/feedback` | Add feedback |
| `GET` | `/api/trainer/follow-count/{trainerId}` | Follow count |
| `GET` | `/api/trainer/follower-count/{playerId}` | Follower count |

### 5. Journal

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/players/{playerId}/journal?entryType={type}` | List journal entries |
| `GET` | `/api/players/{playerId}/journal/{entryId}` | Get single entry |
| `POST` | `/api/players/{playerId}/journal` | Create journal entry |
| `PUT` | `/api/players/{playerId}/journal/{entryId}` | Update journal entry with checklist values |
| `DELETE` | `/api/players/{playerId}/journal/{entryId}` | Delete entry |

### 6. Training

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/training/programs` | Public programs |
| `GET` | `/api/training/sessions/{userId}` | User sessions |
| `GET` | `/api/training/stats/{userId}` | User statistics |

**Exercises:**
- `POST /api/exercises` - Create exercise
- `PUT /api/exercises/{id}` - Update exercise
- `DELETE /api/exercises/{id}` - Delete exercise
- `GET /api/exercises/{id}` - Get exercise details
- `GET /api/exercises/owner/{ownerId}` - Exercises by owner
- `GET /api/exercises/public` - Public exercises
- `GET /api/exercises/category/{category}` - Filter by category
- `GET /api/exercises/difficulty/{difficulty}` - Filter by difficulty
- `GET /api/exercises/search?title={q}` - Search by title
- `GET /api/exercises/media-type/{mediaType}` - Filter by media type

### 7. Goals

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/goals/{athleteId}` | Get athlete goals |
| `POST` | `/api/goals/{athleteId}` | Create goal |
| `PUT` | `/api/goals/{goalId}` | Update goal |

### 8. Gamification

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/players/{playerId}/gamification/achievements/check` | Check achievements |
| `GET` | `/api/players/{playerId}/gamification/badges` | Get player badges |
| `POST` | `/api/players/{playerId}/gamification/badges/{badgeId}/award` | Award badge |
| `GET` | `/api/players/{playerId}/gamification/streak` | Current streak |
| `POST` | `/api/players/{playerId}/gamification/daily-progress` | Calculate daily progress |
| `GET` | `/api/players/{playerId}/gamification/weekly-stats` | Weekly statistics |
| `GET` | `/api/players/{playerId}/gamification/monthly-stats` | Monthly statistics |
| `GET` | `/api/players/{playerId}/gamification/progress-summary` | Progress summary |
| `GET` | `/api/players/{playerId}/gamification/goals/{goalId}/progress` | Goal progress |
| `PUT` | `/api/players/{playerId}/gamification/goals/{goalId}/progress` | Update goal progress |
| `POST` | `/api/players/{playerId}/gamification/points/update` | Update points |
| `POST` | `/api/players/{playerId}/gamification/achievements/initialize` | Initialize system badges |

### 9. Subscriptions

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/users/{userId}/subscription` | Get subscription details |
| `GET` | `/api/users/{userId}/subscription/premium` | Check premium access |
| `GET` | `/api/users/{userId}/subscription/scout-access` | Check scout access |
| `GET` | `/api/users/{userId}/subscription/creator-access` | Check creator access |
| `GET` | `/api/users/{userId}/subscription/plan` | Get subscription plan |
| `POST` | `/api/users/{userId}/subscription/upgrade-premium` | Upgrade to premium |
| `GET` | `/api/users/{userId}/subscription/features/{feature}` | Check feature access |
| `GET` | `/api/users/{userId}/subscription/video-upload-limits` | Video upload limits |
| `GET` | `/api/users/{userId}/subscription/video-analysis-limits` | Video analysis limits |
| `GET` | `/api/users/{userId}/subscription/can-create-official-content` | Can create official content |
| `GET` | `/api/users/{userId}/subscription/can-access-analytics` | Advanced analytics access |
| `GET` | `/api/users/{userId}/subscription/can-use-advanced-filters` | Advanced filters access |

### 10. Scout

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/scout/filters` | Save filter |
| `PUT` | `/api/scout/filters/{id}` | Update filter |
| `DELETE` | `/api/scout/filters/{id}` | Delete filter |
| `GET` | `/api/scout/filters/{id}` | Get filter |
| `GET` | `/api/scout/filters/scout/{scoutId}` | Saved filters |
| `GET` | `/api/scout/filters/search?scoutId={id}&name={n}` | Search filters |
| `POST` | `/api/scout/search` | Search players |
| `GET` | `/api/scout/rankings?scope={s}&scopeValue={v}` | Rankings |
| `GET` | `/api/scout/players/{playerId}/profile` | Scout profile view |

### 11. Conversations & Messages

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/conversations` | Create conversation |
| `POST` | `/api/conversations/{id}/messages` | Send message |
| `GET` | `/api/conversations/{id}` | Get conversation |
| `GET` | `/api/conversations/{id}/messages` | Get messages |
| `GET` | `/api/conversations/{id}/participants` | Get participants |
| `GET` | `/api/conversations/user/{userId}` | User conversations |
| `POST` | `/api/conversations/{id}/participants` | Add participant |
| `DELETE` | `/api/conversations/{id}/participants/{userId}` | Remove participant |

**Legacy Messages:**
- `GET /api/messages/{userId}` - Messages by user
- `POST /api/message` - Send message

### 12. Video Analysis

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/analysis/types` | Available analysis types |
| `POST` | `/api/analysis/sessions` | Create analysis session |
| `POST` | `/api/analysis/analyze` | Analyze video |
| `GET` | `/api/analysis/sessions/{id}/result` | Get analysis result |

### 13. Media

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/videos/{athleteId}` | Videos by athlete |
| `POST` | `/api/videos/upload` | Upload video (multipart/form-data) |

### 14. Rankings

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/ranking/{role}` | Ranking by role (PG,SG,SF,PF,C) |
| `GET` | `/api/ranking/global` | Global ranking |

### 15. Checklist Templates

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/checklist-templates?entryType={type}` | Templates by type |
| `GET` | `/api/checklist-templates/all` | All templates (admin) |
| `GET` | `/api/checklist-templates/{id}` | Single template (admin) |
| `POST` | `/api/checklist-templates` | Create template (admin) |
| `PUT` | `/api/checklist-templates/{id}` | Update template (admin) |
| `DELETE` | `/api/checklist-templates/{id}` | Delete template (admin) |
| `GET` | `/api/checklist-templates/dynamic-options` | Dynamic options |

### 16. Notifications

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/notifications/user/{userId}?limit={n}&unreadOnly={bool}` | User notifications |
| `GET` | `/api/notifications/user/{userId}/unread-count` | Unread count |
| `PUT` | `/api/notifications/{notificationId}/read` | Mark as read |
| `PUT` | `/api/notifications/user/{userId}/read-all` | Mark all as read |
| `DELETE` | `/api/notifications/user/{userId}` | Delete all notifications |
| `POST` | `/api/notifications/test/{userId}` | Send test notification |

**Device Tokens:**
- `POST /api/device-tokens/register` - Register device token
- `GET /api/device-tokens/user/{userId}?platform={p}` - Tokens by user
- `PUT /api/device-tokens/deactivate?token={t}` - Deactivate token
- `PUT /api/device-tokens/user/{userId}/deactivate-all` - Deactivate all
- `PUT /api/device-tokens/device/{deviceId}/deactivate` - Deactivate by device
- `DELETE /api/device-tokens/cleanup` - Cleanup inactive tokens

### 17. AI Training

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/ai/training-programs/generate` | Generate AI program |
| `GET` | `/api/ai/training-programs/{athleteId}` | Programs by athlete |
| `GET` | `/api/ai/training-programs/program/{programId}` | Program details |
| `POST` | `/api/ai/training-programs/{programId}/regenerate` | Regenerate program |
| `GET` | `/api/ai/training-programs/status/{programId}` | Generation status |

### 18. Navigation

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/navigation/sections` | Accessible sections |
| `GET` | `/api/navigation/sections/{sectionId}/access` | Check section access |
| `GET` | `/api/navigation/sections/all` | All sections (admin) |

### 19. Position Metadata

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/positions` | List basketball positions |

### 20. Health Check

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/mvpiq` | Basic health check |

### 21. Basketball Shot Tracking

#### Workout Sessions

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/workouts/sessions?userId={id}` | Create new workout session |
| `GET` | `/api/workouts/sessions/{sessionId}?userId={id}` | Get workout session details |
| `GET` | `/api/workouts/sessions?userId={id}` | Get all player workout sessions |
| `POST` | `/api/workouts/sessions/{sessionId}/end?userId={id}` | End workout session |
| `POST` | `/api/workouts/sessions/{sessionId}/pause?userId={id}` | Pause workout session |
| `POST` | `/api/workouts/sessions/{sessionId}/resume?userId={id}` | Resume workout session |
| `GET` | `/api/workouts/sessions/active?userId={id}` | Get active workout session |

#### Shot Events

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/workouts/sessions/{sessionId}/shots?userId={id}` | Get all shots in session |
| `POST` | `/api/workouts/sessions/{sessionId}/shots?userId={id}` | Add shot event to session |

#### Court Calibration

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/api/workouts/sessions/{sessionId}/calibration?userId={id}` | Save court calibration data |

#### Analytics & Statistics

| Method | Endpoint | Description |
|--------|----------|-------------|
| `GET` | `/api/workouts/{sessionId}/analytics/shot-chart?userId={id}` | Get shot chart visualization |
| `GET` | `/api/workouts/{sessionId}/analytics/stats?userId={id}` | Get session statistics |
| `GET` | `/api/workouts/{sessionId}/analytics/zones?userId={id}` | Get zone statistics |
| `GET` | `/api/workouts/{sessionId}/analytics/hot-zones?userId={id}&limit={n}` | Get hot zone shots |
| `GET` | `/api/workouts/{sessionId}/analytics/cold-zones?userId={id}&limit={n}` | Get cold zone shots |
| `GET` | `/api/workouts/{sessionId}/analytics/career-stats?userId={id}` | Get career statistics |

**Request Examples:**

Create Workout Session:
```json
POST /api/workouts/sessions?userId=550e8400-e29b-41d4-a716-446655440000
{
  "cameraMode": "ANGLE_45",
  "courtType": "HALF_COURT",
  "calibrationData": "{\"homographyMatrix\": [...], \"hoopCenter\": {\"x\": 320, \"y\": 240}}",
  "fps": 30,
  "cameraResolutionWidth": 1920,
  "cameraResolutionHeight": 1080,
  "poseResolution": "256x256",
  "yoloModelId": "yolov5s",
  "moveNetModelId": "movenet_lightning",
  "yoloDelegate": "CPU",
  "poseDelegate": "CPU"
}
```

Add Shot Event:
```json
POST /api/workouts/sessions/session-123/shots?userId=550e8400-e29b-41d4-a716-446655440000
{
  "timestampMs": 123456,
  "shotResult": "MADE",
  "courtX": 4.2,
  "courtY": 6.8,
  "distanceFromHoop": 7.1,
  "releaseAngle": 48.2,
  "releaseVelocity": 12.5,
  "detectionConfidence": 0.91,
  "trackingData": "{\"ballPosition\": {\"x\": 120, \"y\": 330}, \"trajectory\": [...]}",
  "rawPoseFrames": [
    {
      "timestampMs": 1791914820000,
      "keypoints": [
        {"name": "nose", "x": 0.5, "y": 0.3, "confidence": 0.95},
        {"name": "leftEye", "x": 0.48, "y": 0.28, "confidence": 0.92},
        {"name": "rightEye", "x": 0.52, "y": 0.28, "confidence": 0.92},
        {"name": "leftShoulder", "x": 0.42, "y": 0.45, "confidence": 0.88},
        {"name": "rightShoulder", "x": 0.58, "y": 0.45, "confidence": 0.88},
        {"name": "leftElbow", "x": 0.35, "y": 0.55, "confidence": 0.85},
        {"name": "rightElbow", "x": 0.65, "y": 0.55, "confidence": 0.85},
        {"name": "leftWrist", "x": 0.30, "y": 0.65, "confidence": 0.82},
        {"name": "rightWrist", "x": 0.70, "y": 0.65, "confidence": 0.82},
        {"name": "leftHip", "x": 0.45, "y": 0.70, "confidence": 0.90},
        {"name": "rightHip", "x": 0.55, "y": 0.70, "confidence": 0.90},
        {"name": "leftKnee", "x": 0.43, "y": 0.85, "confidence": 0.87},
        {"name": "rightKnee", "x": 0.57, "y": 0.85, "confidence": 0.87},
        {"name": "leftAnkle", "x": 0.42, "y": 0.95, "confidence": 0.84},
        {"name": "rightAnkle", "x": 0.58, "y": 0.95, "confidence": 0.84}
      ],
      "coordinateSpace": "IMAGE_NORMALIZED"
    }
  ]
}
```

Shot Chart Response:
```json
{
  "shots": [
    {
      "x": 4.3,
      "y": 5.6,
      "made": true,
      "distance": 7.2,
      "zone": "THREE_POINT"
    }
  ],
  "sessionStats": {
    "totalShots": 100,
    "madeShots": 63,
    "missedShots": 37,
    "shootingPercentage": 63.0,
    "averageDistance": 6.8,
    "bestZone": "PAINT",
    "worstZone": "THREE_POINT"
  },
  "zoneStats": {
    "paint": {"attempts": 30, "made": 24, "percentage": 80.0},
    "midRange": {"attempts": 25, "made": 15, "percentage": 60.0},
    "threePoint": {"attempts": 35, "made": 18, "percentage": 51.4},
    "corner": {"attempts": 10, "made": 6, "percentage": 60.0}
  }
}
```

---

## Technical Notes

- **Base URL**: All APIs start with `/api/` (except `/mvpiq`)
- **Authentication**: Some APIs require authentication (`@Authenticated`)
- **Format**: All APIs use JSON (`application/json`)
- **Upload**: Video upload uses `multipart/form-data`
- **IDs**: All IDs are UUID format (e.g., `550e8400-e29b-41d4-a716-446655440000`)
