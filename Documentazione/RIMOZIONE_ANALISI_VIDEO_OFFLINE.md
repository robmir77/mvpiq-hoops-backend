# Dismissione analisi video offline

**Data:** 21 dicembre 2026  
**Branch:** `Validation-1.0`  
**Ambito:** backend Quarkus

## Obiettivo

Rimuovere dal backend la pipeline di analisi video offline, ormai sostituita dall'analisi eseguita nel frontend durante il workout. La rimozione non deve cancellare gli algoritmi utili a un futuro consolidamento dell'analisi live.

## Componenti rimossi

- `VideoAnalysisResource`: endpoint `/api/analysis` (tipologie, creazione sessione, analisi, recupero risultato).
- `VideoAnalysisService`, `VideoAnalysisProcessor`, `VideoAnalysisAIService`, `VideoAnalysisFrameService`.
- Entità `VideoAnalysisSession`, `VideoAnalysisResult`, `VideoAnalysisFrame`, `VideoAnalysisType`.
- Repository associati alle quattro entità.
- DTO esclusivi: `AnalysisResultDTO`, `AnalysisSessionResponseDTO`, `CreateAnalysisSessionRequestDTO`, `VideoAnalysisRequestDTO`.
- `service/storage/SupabaseStorageService`, dedicato al download e alla cancellazione dei video della pipeline offline.
- `GET /api/users/{userId}/subscription/video-analysis-limits`, `VideoAnalysisLimits` e il gate `video_analysis`.
- Criteri e seed applicativi per i badge `VIDEO_ANALYSIS_FIRST` e `VIDEO_ANALYSIS_TEN`.
- Punti ranking attribuiti al numero di sessioni video offline.

## Componenti preservati

Non fanno parte della dismissione:
- `MediaResource`, `MediaService`, `VideoUploadFormDTO` e lo storage generico;
- registrazione video e analisi live del workout;
- package `com.mvpiq.service.ia`: tracking palla, rilevamento del ferro, contesto del tiro, traiettoria, parabola e metriche.

In particolare `ShotAnalysisService`, `BallTrackingService`, `HoopDetectionService`, `TrajectoryService` e `ShotMetricsService` restano nel repository come base algoritmica da separare dalla vecchia elaborazione a file e integrare nel workout live. Non costituiscono più un endpoint offline esposto.

## Effetti sui domini collegati

- Il ranking non attribuisce più 10 punti per ogni sessione di analisi video offline. Rimangono i punti da badge/achievement e dalle sessioni TrainingSession, in attesa di una specifica condivisa sull'eventuale contributo delle WorkoutSession.
- I badge video non vengono più inizializzati né valutati dal servizio. Le righe già presenti nel database non vengono cancellate.
- Restano invariati i limiti e l'endpoint di upload media generico: non equivalgono a limiti della vecchia analisi.

## Database e migrazioni

Nessun DDL/DML è stato eseguito. Le tabelle legacy `video_analysis_*` e gli eventuali record rimangono nel database. La loro eventuale eliminazione richiede:
1. identificare il database e il branch realmente collegati al servizio Render;
2. verificare riferimenti e dati residui;
3. preparare una migration SQL esplicita e reversibile ove possibile;
4. applicarla solo dopo il coordinamento del deploy.

## Verifiche ancora necessarie

- CI backend verde dopo la rimozione;
- verifica che non esistano riferimenti residui a classi/endpoint dismessi;
- smoke test delle API media generiche e del workout live;
- verifica separata del deployment Render.

La compilazione/CI non viene anticipata come superata finché il workflow GitHub non riporta esito positivo.
