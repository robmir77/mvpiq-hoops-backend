# Audit completezza implementazioni — Backend MVPiQ Hoops

**Branch di riferimento:** `Validation-1.0`  
**Commit esaminato:** `2a84d8c3fa237a15bae1d75da6fe465ec171ca94`  
**Avvio audit:** 21 dicembre 2026  
**Stato:** audit in corso. Questo documento registra esclusivamente evidenze statiche e test effettivamente eseguiti; non certifica il comportamento in produzione.

## 1. Obiettivo e metodo

L'audit verifica che le funzionalità dichiarate dal backend siano implementate e collegate, non soltanto che esistano endpoint o classi.

Per ogni dominio si segue la catena:

1. Resource / endpoint o WebSocket;
2. Service e regole applicative;
3. Repository, entità e persistenza;
4. chiamanti e client mobile;
5. test automatici e prove runtime.

### Classificazione

- **Completa:** implementazione coerente e verificata con test adeguati.
- **Parziale:** una parte del comportamento è presente, ma mancano passaggi o garanzie.
- **Incompleta:** stub, percorso interrotto o comportamento dichiarato non implementato.
- **Non collegata:** codice presente ma non raggiunto dai flussi attivi.
- **Da verificare:** evidenza insufficiente per una conclusione.

Una valutazione statica non viene promossa a "completa" senza test. I rilievi potenziali di sicurezza restano distinti dalle vulnerabilità confermate.

## 2. Stato dell'audit

| Dominio | Stato |
|---|---|
| Workout live — Resource/Service/Repository/Entity | Confronto FE/BE statico eseguito; contratti e persistenza da correggere/verificare |
| WebSocket workout | Rischio autenticazione handshake + limite multi-client; test runtime aperti |
| Autenticazione e ownership REST | Rischio IDOR: userId query non confrontato col JWT nei metodi workout esaminati |
| Analytics e statistiche | Prima analisi workout; definizioni funzionali e confronto FE aperti |
| CV, scouting, trainer | Da analizzare |
| Eventi, messaggi, esercizi e media | Da analizzare |
| Subscription, achievement e notifiche | Da analizzare |
| Servizi esterni, configurazione e deployment | Ricognizione documentale disponibile; prove operative aperte |
| Analisi video offline legacy | Trattata separatamente in `MAPPATURA_DIPENDENZE_ANALISI_OFFLINE.md`; dismissione pianificata |

## 3. Workout live — evidenze statiche

### 3.1 Sessioni

**Sorgenti:** `WorkoutResource.java`, `WorkoutService.java`, `WorkoutSessionRepository.java`, `WorkoutSession.java`.

La Resource espone creazione, lettura, elenco, eliminazione, chiusura, pausa, ripresa e recupero sessione attiva. Il Service implementa transizioni di stato `ACTIVE`, `PAUSED`, `COMPLETED` e verifica la relazione sessione/giocatore con `findByIdAndPlayer` nelle operazioni per sessione.

**Valutazione:** parziale, in attesa di test d'integrazione e verifica del contratto FE.

**Questioni aperte:**
- la prevenzione di più sessioni attive per lo stesso giocatore è realizzata con una lettura preventiva; non è dimostrata una garanzia atomica contro richieste concorrenti;
- va verificato se l'identità autenticata corrisponde sempre al `userId` passato dal client, oltre al controllo della relazione sessione/giocatore;
- la durata statistica non sottrae il tempo trascorso in stato `PAUSED`.

### 3.2 Eventi tiro

**Sorgenti:** `WorkoutResource.java`, `WorkoutService.java`, `ShotEventRepository.java`, `ShotEvent.java`.

Il Service verifica che la sessione appartenga al giocatore e sia `ACTIVE`, valida sintatticamente `trackingData` quando presente, persiste l'evento e ricalcola i contatori sessione interrogando il repository.

**Valutazione:** implementazione presente; completezza e correttezza da verificare con test PostgreSQL e confronto payload mobile.

**Questioni aperte:**
- il ricalcolo dei contatori esegue conteggi sul database dopo ogni tiro; valutarne il costo solo con misure, senza cambiare ora il comportamento;
- verificare semantica dei risultati, unità di misura, timestamp e coordinate rispetto al client;
- verificare comportamento concorrente se più eventi vengono registrati simultaneamente.

### 3.3 Frame singolo e batch

**Sorgenti:** `WorkoutResource.java`, `WorkoutService.java`, `WorkoutFrameDataRepository.java`, `WorkoutFrameData.java`.

Entrambi i percorsi persistono i dati del frame e verificano sessione/giocatore e stato `ACTIVE`, ma il batch restituisce immediatamente quando `frames` è null o vuoto, prima di verificare esistenza, ownership e stato della sessione.

**Valutazione:** parziale; comportamento del batch vuoto incoerente con quello del frame singolo.

**Rilievo WF-001 — Priorità bassa/media, da decidere sul contratto API**
- Evidenza: `WorkoutService.saveFrameDataBatch()` esegue il return per lista vuota prima di `findByIdAndPlayer()`.
- Effetto: una richiesta batch vuota può ricevere successo anche con sessione inesistente o non appartenente all'utente.
- Non c'è scrittura dati in questo caso.
- Azione proposta: decidere se una lista vuota debba essere rifiutata con 400 o accettata come no-op; uniformare la verifica di sessione al contratto scelto e aggiungere test.

### 3.4 Calibrazione

**Sorgenti:** `WorkoutResource.java`, `WorkoutService.java`, `CourtCalibrationRepository.java`, `CourtCalibration.java`.

Salvataggio e recupero sono implementati; il recupero usa la calibrazione più recente per sessione. Il salvataggio non impone nel Service che la sessione sia `ACTIVE`, a differenza dei frame e degli eventi tiro.

**Valutazione:** da verificare rispetto al requisito: è consentito calibrare una sessione in pausa o completata? Verificare anche formato e dimensione della matrice omografica, coordinate e unità con il mobile.

### 3.5 Pose analysis

**Sorgenti:** `WorkoutResource.java`, `WorkoutService.java`, `PoseAnalysisRepository.java`, `PoseAnalysis.java`.

Il Service verifica ownership della sessione, recupera l'evento tiro e verifica che l'evento appartenga alla sessione indicata, quindi persiste i valori di analisi. Non viene verificato che la sessione sia attiva.

**Valutazione:** persistenza implementata; origine e validità dei valori non dimostrate dal backend. Il backend salva valori ricevuti, non esegue qui inferenza pose.

**Questioni aperte:** verificare se il mobile invia realmente questo endpoint, se i valori sono calcolati nel workout live e se è consentito associare più analisi allo stesso tiro.

### 3.6 Statistiche realtime

**Sorgente:** `WorkoutService.getRealtimeStats()`.

Sono calcolati conteggio tiri, percentuale realizzazione, streak, medie di angolo/velocità, zone, ultimi tiri e durata.

**Rilievo WF-002 — Priorità media, definizione funzionale da validare**
- La durata è `endTime - startTime`, o `now - startTime` per sessione aperta. Non sottrae gli intervalli in pausa.
- Le heat zone usano soltanto `distanceFromHoop`: soglie 4.0, 7.0 e 8.0. Le categorie `CORNER_3` e `TOP_3` non sono distinguibili geometricamente con la sola distanza.
- La lista dei tiri recenti dipende dall'ordinamento crescente per `timestampMs` del repository e prende gli ultimi dieci elementi.
- La streak scorre la lista in ordine inverso e conta le realizzazioni consecutive a partire dall'ultimo tiro.

**Valutazione:** calcoli implementati, ma semantica di durata e zone non sufficientemente definita per considerare le statistiche complete. Non cambiare le formule prima del confronto con il significato atteso nel FE.

## 4. WebSocket workout

**Sorgente:** `WorkoutLiveSocket.java`; endpoint `/api/workouts/live/{sessionId}`.

### Evidenze
- `onOpen` richiede un parametro query `userId` e ne verifica il formato UUID.
- Non è presente nella classe un controllo diretto che associ il principal autenticato a quel `userId`, né un controllo esplicito di ownership nella fase di handshake.
- `onMessage` registra il testo ricevuto; non interpreta ping o comandi.
- `broadcastStats()` è schedulato ogni secondo e richiama `getRealtimeStats(sessionId, userId)`.
- La mappa `sessions` contiene una sola Session per `sessionId`; una seconda connessione sovrascrive la prima.
- `onClose` e `onError` rimuovono la voce per sessione senza verificare che la connessione che si chiude sia ancora quella registrata.
- `pushStats()` esiste, ma nella call-chain di `WorkoutService` esaminata non compare una chiamata dopo la registrazione del tiro.

### Rilievi
**WF-003 — Backlog pre-produzione, sicurezza handshake da verificare**
- Il solo parametro query `userId` non dimostra l'identità dell'utente.
- Il broadcast successivo usa un metodo che verifica sessione/giocatore; non è stata però dimostrata l'autorizzazione dell'handshake.
- Verificare configurazione JWT/WebSocket e comportamento effettivo con utenti diversi prima di classificare come vulnerabilità confermata.

**WF-004 — Priorità media, multi-client e race**
- Il modello supporta un solo riferimento di connessione per sessione.
- Una connessione precedente che si chiude dopo essere stata sostituita può rimuovere la nuova associazione.
- Definire il requisito (solo atleta oppure atleta + coach) e aggiungere test di concorrenza.

**WF-005 — Priorità media, push immediato non dimostrato**
- Il commento di `pushStats()` dichiara un uso dopo ogni tiro, ma non è stata trovata la chiamata nel flusso di `WorkoutService` esaminato.
- Il broadcast schedulato rimane presente; non si deve documentare una notifica immediata per tiro.

## 4.1 Confronto contratto mobile/backend

**Sorgenti mobile:** `workouts.api.ts`, `workoutAsyncQueue.ts`, `WorkoutSessionRuntime.ts`, `ShotEventBuilder.ts`, `StatsScreen.tsx`, `workouts.types.ts`.

**Sorgenti backend:** `WorkoutResource.java`, `ShotAnalyticsResource.java`, `PlayerAnalyticsResource.java`, `WorkoutService.java`, `ShotAnalyticsService.java`, `ShotEventRequest.java`, `ShotEvent.java`, `ShotChartResponse.java`.

### Rilievi aggiuntivi

**WF-006 — Backlog pre-produzione, identità/ownership REST**
- Le Resource workout ricevono `userId` dalla query string e passano tale valore ai Service.
- I Service verificano che la sessione appartenga al player indicato, ma nei metodi esaminati non confrontano quel valore con il subject dell'identità JWT.
- Il token emesso da `AuthService` usa l'UUID utente come `sub`; l'associazione è quindi disponibile per un controllo server-side.
- Un utente autenticato potrebbe tentare di accedere a sessioni altrui sostituendo `userId`. L'esito effettivo dipende dalle altre protezioni e va dimostrato con test HTTP usando due identità distinte.
- Azione: ricavare l'utente dal principal/JWT sul backend; non considerare attendibile il parametro client per stabilire ownership. Definire separatamente i permessi TRAINER/ADMIN per accesso delegato.

**WF-007 — Priorità alta, idempotenza eventi tiro assente nel BE**
- Il mobile crea `shotId` e la coda persistente ritenta l'invio in caso di errore/rete.
- `ShotEventRequest` e `ShotEvent` non contengono `shotId`; il repository non espone una ricerca/unique constraint per l'ID client.
- Un evento già persistito ma con risposta persa può essere inviato di nuovo e conteggiato due volte.
- Azione: introdurre idempotenza server-side con vincolo univoco per sessione + shotId e risposta stabile in caso di retry; verificare migrazione DB e compatibilità dati prima dell'intervento.

**WF-008 — Priorità alta, enum risultato incompatibile**
- Il mobile normalizza alcuni risultati a `UNCERTAIN`.
- L'enum backend `ShotEvent.ShotResult` ammette `MADE`, `MISS`, `BLOCKED`, `AIRBALL`, ma non `UNCERTAIN`.
- Il payload può quindi fallire in deserializzazione quando invia `UNCERTAIN`.
- Azione: concordare il vocabolario canonico FE/BE e testare ogni valore, inclusi AIRBALL e BLOCKED. Non cambiare l'enum senza migrazione/compatibilità dei dati esistenti.

**WF-009 — Priorità alta, payload tiro parzialmente persistito**
- Il mobile invia `shotId`, `trajectory`, `courtPositionQuality` e `schemaVersion`.
- I campi non sono presenti nel DTO/entity BE esaminati. `trackingData` conserva una rappresentazione JSON, ma non sostituisce campi strutturati interrogabili e versionati.
- `releaseVelocity` è valorizzato a `undefined` nel builder mobile.
- Azione: definire schema canonico e persistenza strutturata prima di dichiarare completa la pipeline di shot analysis.

**WF-010 — Priorità alta, proiezione posizione sul campo placeholder**
- `ShotEventBuilder.calculateCourtPosition()` dichiara TODO per l'omografia e usa una moltiplicazione delle coordinate normalizzate per dimensioni campo; restituisce anche una posizione con qualità `UNAVAILABLE`.
- Nel flusso automatico `WorkoutSessionRuntime` passa esplicitamente `calibration: undefined` al builder, nonostante esistano configurazione e metodo `setCalibration()`.
- Di conseguenza shot chart, distanze e heat zones possono basarsi su coordinate approssimate/non calibrate.
- Azione: collegare la calibrazione reale e validare omografia, origine, orientamento, camera front/back e unità con fixture geometriche; non usare posizioni `UNAVAILABLE` per statistiche spaziali affidabili.

**WF-011 — Priorità alta, risposta statistiche zone incompatibile**
- Mobile `StatsScreen` tratta `getZoneStatistics()` come `ZoneStatistics[]` e invoca `.map()`.
- Backend `ShotAnalyticsResource` restituisce `ShotChartResponse.ZoneStats`, un oggetto con proprietà `paint`, `midRange`, `threePoint`, `corner`.
- Il rendering mobile può fallire perché il valore ricevuto non è un array.
- Azione: allineare DTO e consumer e aggiungere test di contratto con JSON reale.

**WF-012 — Priorità alta, hot/cold zones non riferite alla sessione e DTO incompatibile**
- Le route includono `sessionId`, ma `ShotAnalyticsService.getHotZones/getColdZones` interrogano i tiri recenti del giocatore senza filtro sessione.
- Il backend restituisce `ShotPoint` con `made`, `distance`, `zone`; il mobile `StatsScreen` legge `shotResult` e `distanceFromHoop`.
- Quindi i risultati possono includere altre sessioni e la UI può rappresentare come mancati tiri realizzati, oltre a non mostrare la distanza attesa.
- Azione: definire se hot/cold sono statistiche di sessione o carriera; correggere path/query/DTO coerentemente.

**WF-013 — Priorità media, endpoint batch tiri non implementato**
- Il mobile espone `addShotEventsBatch()` e chiama `POST /workouts/sessions/{id}/shots/batch`.
- Nella `WorkoutResource` esaminata non esiste la route batch; il percorso attivo della coda usa invece `addShotEvent()` singolo.
- La funzione API batch risulta quindi non supportata dal backend, ma non è dimostrato che sia usata dal flusso attivo.
- Azione: verificare i call-site completi; implementare solo se richiesto dal prodotto, altrimenti rimuovere l'API inutilizzata.

**WF-014 — Priorità media, coordinate e categorie delle zone**
- Le categorie `CORNER` e `THREE_POINT` vengono determinate soltanto da soglie di distanza dal canestro, senza geometria della linea da tre o posizione laterale.
- La logica è replicata in realtime e analytics.
- Azione: classificare le zone tramite coordinate campo calibrate e geometria FIBA/NBA configurata; mantenere i dati storici e distinguere le sessioni con posizione non attendibile.

**WF-015 — Priorità media, push WebSocket immediato non collegato**
- `pushStats()` non ha call-site dimostrato; la coda mobile registra il tiro via REST e il WebSocket riceve statistiche tramite broadcast schedulato.
- Azione: decidere se il broadcast ogni secondo è sufficiente; altrimenti collegare un evento dopo la persistenza senza duplicare query costose.

### UI statistiche: effetto dei contratti attuali
- `StatsScreen` invoca `.map()` su `zoneStats` che il backend restituisce come oggetto: incompatibilità strutturale.
- `ShotRow` legge `shotResult` e `distanceFromHoop`, ma la risposta hot/cold costruita dalla Resource contiene `made` e `distance`.
- I metodi hot/cold sono esposti sotto un path con `sessionId`, ma il Service non lo usa.

## 4.2 Backlog sicurezza — da completare prima della produzione

**Decisione di progetto (21 dicembre 2026):** MVPiQ Hoops è ancora in sviluppo/validazione; non contiene dati reali e gli account attuali sono fittizi. Le verifiche e le correzioni di sicurezza riportate in questa sezione sono quindi backlog pre-produzione, non attività bloccanti per la prosecuzione dello sviluppo corrente. Non sono state eseguite modifiche o rotazioni di credenziali in questo intervento.

La decisione non equivale a una certificazione: i rilievi restano aperti e dovranno essere chiusi, verificati con test e documentati prima dell'esposizione pubblica o dell'inserimento di dati reali.



**SF-001 — Priorità alta, WebSocket senza autenticazione esplicita**
- `WorkoutLiveSocket` non dichiara `@Authenticated` né verifica principal/token in `onOpen`; usa un `userId` ricevuto via query.
- Nei file di configurazione applicativa esaminati non è stata trovata una policy HTTP esplicita dedicata a `/api/workouts/live/*`.
- Il metodo di broadcast verifica la relazione sessione/giocatore usando il valore fornito dal client, ma non dimostra l'identità di chi ha aperto il socket.
- Classificazione: rischio elevato, handshake da testare in ambiente controllato prima di dichiarare la vulnerabilità runtime confermata.
- Azione: autenticare l'handshake tramite meccanismo compatibile con React Native WebSocket e derivare l'utente dall'identità verificata; testare token assente, scaduto, utente non proprietario e trainer autorizzato.

**SF-002 — Priorità alta, filtro di sicurezza da verificare**
- `RoleBasedSecurityFilter.filter()` effettua un cast diretto di `SecurityContext.getUserPrincipal()` a `SecurityIdentity`.
- Il principal JWT/Quarkus normalmente è un oggetto `Principal`, non l'istanza `SecurityIdentity`; il cast può causare `ClassCastException`.
- `SecurityIdentityRoleMapper` dichiara un metodo `map()`, ma la classe esaminata non implementa l'interfaccia Quarkus `SecurityIdentityAugmentor`; non è quindi dimostrata la sua registrazione nella pipeline di autenticazione.
- Classificazione: anomalia statica da verificare con test Quarkus autenticati e non autenticati; non modificare il filtro senza prima riprodurre il comportamento reale.

**SF-003 — Priorità alta, segreti in configurazioni versionate**
- I file `application.properties`, `application_cloud.properties`, `application_local.properties` e `application_neon.properties` contengono credenziali/chiavi in chiaro nel repository.
- Non si riportano qui i valori. La sola sostituzione con variabili ambiente non elimina i valori dalla cronologia Git.
- Azione: verificare quali credenziali sono ancora attive, ruotarle presso i rispettivi provider e spostare la configurazione su secret store/variabili Render. La bonifica della cronologia Git è un'attività separata e coordinata.

## 5. Test disponibili e limiti

Alla data dell'audit è stata riportata dall'utente una esecuzione locale `mvn clean test` con 14 test superati e nessun fallimento:
- `DatabaseConnectivityTest`: SELECT 1 sul datasource configurato;
- `GreetingResourceTest`: test endpoint;
- `WorkoutEntityDefaultsTest`: 4 test POJO/default;
- `WorkoutServiceTest`: 8 test isolati con Mockito.

Questi test non dimostrano ancora:
- persistenza ORM delle entità workout;
- esecuzione delle query Panache su PostgreSQL;
- mapping JSONB e converter `RawPoseFrameConverter`;
- integrità referenziale/cascade e rollback transazionali;
- autenticazione/ownership HTTP o WebSocket;
- compatibilità dei payload con il client mobile.

La connessione JDBC e `SELECT 1` sono stati verificati dal PC verso il branch Neon di test, ma il test non ha eseguito DDL o DML. Il branch Neon è stato creato come copia del branch production e contiene dati preesistenti: non usarlo per test di scrittura. Le prove di persistenza devono usare PostgreSQL effimero/sintetico (CI o locale) o un database isolato vuoto.

## 6. Piano di verifica successivo

1. Chiudere prima i rilievi sicurezza SF-001/SF-002 e la verifica ownership con due identità JWT.
2. Definire il contratto canonico ShotEvent, enum risultati, shotId idempotente e schemaVersion.
3. Allineare DTO/consumer di statistiche zone e hot/cold; decidere il requisito batch.
4. Collegare la calibrazione effettiva e validare coordinate/zone con fixture geometriche.
5. Aggiungere test d'integrazione PostgreSQL per create/read/update/delete sessione, tiro, frame singolo/batch, calibrazione e pose analysis.
6. Verificare JSONB, converter raw pose, relazioni, cascade e rollback.
7. Testare WebSocket: handshake, utente non proprietario, connessioni multiple, chiusura concorrente, errori e frequenza broadcast.
8. Validare con il prodotto la semantica delle statistiche (pause, heat zones, streak e ultimi tiri).
9. Solo dopo l'esito dei test, classificare ogni funzionalità come completa, parziale o incompleta e aprire interventi mirati.

## 8. Altri domini: gamification, ranking, subscription e profili

Questa sezione è una prima analisi statica di Resource e Service; non sostituisce il confronto completo con tutti i consumer FE né test runtime.

### 8.1 Subscription

**Sorgenti:** `SubscriptionResource.java`, `SubscriptionService.java`.

**SUB-001 — Priorità alta, subscription simulata**
- `isPremium()` restituisce true per ogni utente con ruolo PLAYER; il commento nel codice dichiara che è una semplificazione temporanea.
- `upgradeToPremium()` verifica l'esistenza dell'utente e scrive un log, ma non aggiorna alcun piano o abbonamento persistito.
- `getSubscriptionDetails()` restituisce date start/end calcolate al momento della richiesta (30 giorni prima/dopo) e `active=true`; non legge una sottoscrizione reale.
- I limiti video sono costanti per piano; nei metodi esaminati non è presente il conteggio dell'utilizzo mensile né un controllo che blocchi il superamento dei limiti.
- `canAccessFeature()` valuta ruolo/piano simulato, non uno stato di pagamento.
- Azione: definire esplicitamente se subscription è ancora mock/prototipo; non esporre upgrade come operazione reale e non usare questi dati per enforcement commerciale finché non esistono persistenza, provider pagamenti, webhook e controlli d'uso.

### 8.2 Achievement, progress e ranking

**Sorgenti:** `AchievementService.java`, `GamificationEngine.java`, `ProgressTrackingService.java`, `RankingCalculationService.java`, `GamificationResource.java`.

**GAM-001 — Priorità alta, workout live non integrato con gamification/progress**
- I servizi esaminati calcolano sessioni, progressi e punti usando `TrainingSessionRepository`.
- Il workout live persiste invece in `WorkoutSession`; `WorkoutService` non invoca direttamente AchievementService, GamificationEngine o ProgressTrackingService.
- Di conseguenza non è dimostrato che una sessione workout live contribuisca a achievement, streak, progressi settimanali/mensili o ranking.
- Azione: definire se `TrainingSession` rappresenta un'entità distinta o una registrazione aggregata; integrare una sola fonte canonica senza contare due volte lo stesso allenamento.

**GAM-002 — Priorità alta, streak non rappresenta giorni consecutivi**
- `ProgressTrackingService.getCurrentStreak()` restituisce il conteggio totale dei log `DAILY_PROGRESS`.
- `AchievementService.getStreakDays()` usa lo stesso conteggio.
- Il numero non verifica date consecutive né deduplica i log giornalieri; i badge WEEK_STREAK/MONTH_STREAK possono quindi basarsi sul numero di log, non su una vera sequenza di giorni.
- `GamificationEngine.checkStreak()` calcola uno streak da `TrainingSession`, ma il valore viene scritto come log `STREAK_UPDATE`; i metodi sopra non leggono tale valore.
- Azione: definire la regola di streak (giorni calendario, fuso orario, tolleranza del giorno corrente) e usare un calcolo unico con test su date mancanti e più sessioni nello stesso giorno.

**GAM-003 — Priorità media, endpoint streak non restituisce lo streak**
- `GamificationResource.getCurrentStreak()` chiama `checkStreak()` e risponde con payload `null`, non con il valore calcolato.
- Azione: restituire un DTO con streak corrente e, se necessario, record storico.

**GAM-004 — Priorità alta, logica legacy video analysis ancora nei punteggi e badge**
- Achievement include `VIDEO_ANALYSIS_FIRST` e `VIDEO_ANALYSIS_TEN` basati su `VideoAnalysisSessionRepository`.
- RankingCalculationService aggiunge punti per il numero di `VideoAnalysisSession`.
- Questo dipende dalla vecchia funzionalità offline in corso di rimozione e non riflette l'analisi tiro live del workout.
- Azione: decidere la sostituzione funzionale prima di rimuovere tabelle/repository; non lasciare badge o ranking che dipendono da una funzione dismessa.

**RANK-001 — Priorità alta, ranking per scope non implementati completamente**
- `recalculateAllRankings()` invoca gli scope GLOBAL, COUNTRY, AGE e ROLE tutti con `scopeValue=null`.
- `updatePlayerRankings()` aggiorna GLOBAL e ROLE con valore null; il commento dichiara che paese/età sono saltati.
- I bonus per ruolo e paese sono valori fissi; il calcolo per età restituisce bonus statici per fascia, senza una graduatoria relativa dimostrata.
- Il punteggio base usa sessioni `TrainingSession` e sessioni `VideoAnalysisSession`, non `WorkoutSession`.
- Azione: specificare il significato di ogni scope, i criteri di eleggibilità e la fonte dati; fino ad allora esporre solo gli scope effettivamente calcolati.

### 8.3 Autorizzazione e ownership in profili, goal, CV e trainer

**SEC-004 — Priorità alta, ownership goal non verificata**
- `GoalResource` aggiorna e cancella un goal usando solo `goalId`; non confronta il proprietario con l'identità autenticata.
- `ProgressTrackingService.updateGoalProgress(goalId,...)` e `getGoalProgress(goalId)` non ricevono/validano il proprietario.
- Azione: recuperare goal per ID + owner e ricavare owner dal principal; definire ruoli delegati.

**SEC-005 — Priorità alta, profilo atleta modificabile tramite ID fornito**
- `PlayerResource` aggiorna profilo e immagine cercando il player per `playerId`, senza verifica visibile che l'utente autenticato sia il proprietario o abbia ruolo amministrativo.
- La stessa osservazione vale per il fallback JSON che imposta direttamente `avatarUrl`.
- Azione: testare e applicare ownership server-side e autorizzazione esplicita per ogni metodo di modifica.

**SEC-006 — Priorità alta, CV non vincolato al proprietario**
- `PlayerCvResource` limita alcuni metodi a ruoli, ma `PLAYER` può invocare update/share/highlight su un `playerId` arbitrario; `PlayerCvService` non confronta il playerId con il principal.
- In `addHighlight()`, quando viene fornito un `mediaId`, il Service recupera il MediaAsset ma non verifica che sia del player o che sia condivisibile.
- Azione: verificare owner del CV e del MediaAsset; consentire accesso delegato solo a ruoli e relazioni esplicitamente autorizzati.

**SEC-007 — Priorità alta, operazioni trainer non legate all'identità**
- `TrainerResource` richiede autenticazione ma accetta `trainerId` nel body/query/path.
- `TrainerService.followPlayer()` verifica che l'ID indicato abbia ruolo TRAINER, ma non che corrisponda al chiamante. Altri metodi si basano sul rapporto trainer/player o sull'ID fornito senza un controllo diretto del principal.
- Azione: derivare trainerId dall'identità autenticata e mantenere il controllo di relazione con il giocatore.

**SEC-008 — Priorità alta, gamification mutabile da chiamanti non vincolati**
- `GamificationResource` espone check/award badge, aggiornamento punti, progress goal e inizializzazione badge senza annotazioni `@RolesAllowed` o verifica locale dell'ownership.
- L'eventuale filtro globale non sostituisce il controllo di ruolo e proprietario sul singolo endpoint.
- Azione: separare endpoint self-service da operazioni amministrative; impedire assegnazioni arbitrarie di badge/punti da parte di un utente ordinario.

## 10. Scouting, esercizi, eventi, conversazioni e media

### 10.1 Scouting

**Sorgenti:** `ScoutResource.java`, `ScoutService.java`.

**SCOUT-001 — Priorità alta, funzioni scouting placeholder**
- `searchPlayers()` costruisce una stringa query ma non la esegue e restituisce sempre `List.of()`.
- `getPlayerRankings()` restituisce sempre `List.of()`.
- `getPlayerScoutProfile()` restituisce sempre `Optional.empty()`.
- Le tre route sono esposte in `ScoutResource`; esistenza dell'endpoint non equivale a funzionalità.
- Azione: implementare query, ranking e profilo sulla base di requisiti e dati effettivamente disponibili; aggiungere test per filtri e paginazione.

**SCOUT-002 — Priorità alta, filtri salvati senza ownership**
- Creazione riceve `scoutId` dal body e verifica soltanto che l'utente esista; non verifica ruolo SCOUT né corrispondenza col principal nel Service.
- Update/delete/get per `filterId` non verificano che il filtro appartenga allo scout autenticato.
- Azione: ricavare scoutId dal JWT, verificare ruolo e filtrare ogni operazione per ID + proprietario.

### 10.2 Esercizi

**EX-001 — Priorità alta, update/delete senza ownership**
- `ExerciseResource` richiede autenticazione a livello classe, ma non dichiara ruoli per update/delete.
- `ExerciseService.updateExercise()` e `deleteExercise()` recuperano l'esercizio per ID e non verificano owner.
- La creazione accetta `ownerId` dal client; quando riceve `mediaId`, il Service collega il media senza verificarne la proprietà.
- Azione: imporre ruoli e ownership per create/update/delete e validare proprietà/visibilità del media collegato.

### 10.3 Conversazioni e messaggi

**MSG-001 — Priorità alta, lettura conversazione senza controllo partecipante**
- `ConversationResource` richiede autenticazione, ma `getConversation()`, `getConversationMessages()` e `getConversationParticipants()` non verificano che l'utente sia membro della conversazione.
- `ConversationService.getConversationMessages()` legge direttamente per conversationId.
- Azione: ogni lettura deve verificare membership (o permesso amministrativo/delegato) prima di restituire dati.

**MSG-002 — Priorità alta, identità mittente fornita dal client**
- `sendMessage` riceve `senderId` nel body; il Service verifica che quell'ID sia partecipante, ma non lo confronta con il principal autenticato.
- `createConversation` accetta participantIds dal client e non riceve l'identità del creatore come parametro esplicito.
- `addParticipant/removeParticipant` non verificano nel Service che il chiamante sia autorizzato a modificare i partecipanti.
- Azione: usare sempre l'utente del token e definire chi può creare conversazioni, invitare e rimuovere partecipanti.

**MSG-003 — Priorità media, stato lettura non implementato**
- `ConversationResource.markAsRead()` restituisce 200 con messaggio di successo, ma è un no-op; il commento indica che il campo `read_at` non è implementato.
- Azione: implementare stato di lettura per partecipante/messaggio oppure non dichiarare l'operazione completata.

**MSG-004 — Priorità media, media allegato non associato**
- `ConversationService.sendMessage()` ottiene un riferimento JPA a `MediaAsset` ma non lo assegna al messaggio; il commento nel codice segnala che manca repository/associazione.
- Azione: completare la relazione e verificare ownership del media prima dell'associazione.

**MSG-005 — Priorità alta, endpoint messaggi alternativo**
- `MessageResource` espone lettura per `userId` e invio diretto da `MessageDTO.toEntity()`, senza controlli di partecipazione o ownership visibili nel Resource/Service.
- Questo crea un secondo percorso distinto da `ConversationResource`, con regole differenti.
- Azione: individuare i consumer FE e convergere su un solo percorso applicativo che applichi gli stessi controlli.

### 10.4 Eventi

**EVT-001 — Priorità alta, identità evento/RSVP demandata a ID client**
- `EventResource` non dichiara `@Authenticated` o `@RolesAllowed` nei metodi esaminati.
- `creatorId` e `userId` sono query parameter passati ai Service. Il Service controlla che il creatorId fornito coincida con il creatore dell'evento, ma non che corrisponda al principal autenticato.
- Join, leave e RSVP usano l'ID utente fornito dal client.
- Azione: derivare creator/user dal token e definire le operazioni pubbliche (lettura eventi pubblici) rispetto a quelle autenticate.

**EVT-002 — Priorità media, creazione location**
- `createLocation()` associa la location all'utente indicato, senza validare nel Service che l'utente esista né che sia autorizzato a creare location.
- Azione: validare identità, ruolo e campi obbligatori; testare la relazione createdBy.

### 10.5 Media e upload

**MED-001 — Priorità alta, upload non collegato all'identità**
- `MediaResource.uploadVideo()` legge `userId` dal form multipart e lo passa al Service; non è visibile un confronto col principal.
- `MediaService.uploadVideo()` persiste il media per quell'ownerId e invia il file allo storage.
- Azione: ricavare owner dal token, validare tipo/dimensione reale del file e applicare i limiti di piano se il caricamento resta una funzione supportata.

**MED-002 — Priorità media, limiti subscription non applicati**
- `SubscriptionService` restituisce limiti video nominali, ma `MediaService.uploadVideo()` non consulta il servizio subscription né conteggia l'uso mensile.
- La configurazione base imposta anche un limite HTTP globale di 10 MB, diverso dai limiti nominali per piano.
- Azione: definire il limite effettivo lato server, implementare quota atomica e distinguere upload generico da vecchio upload video-analysis.

**MED-003 — Priorità media, content type fisso**
- `SupabaseStorageService.uploadVideo()` invia sempre `Content-Type: video/mp4`, indipendentemente dal contenuto effettivo del file.
- Azione: validare MIME/codec e formato ammesso, oppure dichiarare esplicitamente il solo supporto MP4.

### 10.6 Training

**TRN-001 — Priorità media, modello training distinto dal workout live**
- `TrainingService` e `TrainingResource` leggono `TrainingSession`; il workout live usa `WorkoutSession`.
- I servizi progress/gamification/ranking esaminati si basano sul primo modello, non sul secondo.
- Azione: chiarire se sono due concetti di prodotto distinti o se le sessioni workout devono alimentare il dominio training; evitare doppio conteggio.

## 12. Autenticazione, notifiche e documenti

### 12.1 Autenticazione e gestione credenziali

**AUTH-001 — Priorità critica, registrazione con ruolo arbitrario**
- `RegisterDTO` espone il campo `role`.
- `AuthService.register()` usa il ruolo richiesto dal client e crea l'assegnazione RBAC corrispondente; non limita la registrazione pubblica a PLAYER.
- Se il ruolo richiesto esiste nel database, il flusso può assegnare ruoli privilegiati a un nuovo account.
- Azione immediata: registrazione pubblica deve assegnare sempre PLAYER; assegnazione ruoli privilegiati deve richiedere un flusso amministrativo separato. Aggiungere test che tentino ogni ruolo.

**AUTH-002 — Priorità critica, chiave privata JWT versionata**
- Il repository contiene `src/main/resources/privateKey.pem`; la configurazione JWT fa riferimento a `privateKey.pem` per firmare token.
- Se questa è la chiave effettiva usata da Render, chiunque abbia accesso al repository potrebbe firmare token.
- Azione: considerare la chiave esposta, generare una nuova coppia, distribuire la chiave privata via secret store e la pubblica di verifica coerente; revocare/sostituire la coppia in modo coordinato. Non cancellare il file prima di aver predisposto la rotazione e verificato il deployment.

**AUTH-003 — Priorità alta, compatibilità con password in chiaro**
- `PasswordUtils.verifyWithSaltString()` confronta direttamente la password ricevuta con il valore salvato quando la stringa non contiene il separatore salt/hash.
- Questo mantiene compatibilità con eventuali record legacy in chiaro e non effettua upgrade automatico dell'hash dopo login.
- Azione: censire i record legacy senza esporre password, forzare reset o migrazione sicura e rimuovere il fallback plaintext.

**AUTH-004 — Priorità alta, filtro e mapping identità da verificare**
- `RoleBasedSecurityFilter` esegue un cast di `getUserPrincipal()` a `SecurityIdentity`; verificare con test Quarkus autenticati che il principal runtime sia compatibile.
- I controlli path usano stringhe contenenti `/api/...`; verificare il valore effettivo di `UriInfo.getPath()` perché il path JAX-RS è normalmente relativo e senza slash iniziale.
- `SecurityIdentityRoleMapper` non implementa nell'implementazione esaminata l'interfaccia `SecurityIdentityAugmentor`; non è dimostrato che venga invocato dalla pipeline Quarkus.
- Azione: testare mapping subject/ruoli/attributi e ogni policy con richieste reali; evitare di affidare la sicurezza a un filtro non verificato.

**AUTH-005 — Priorità alta, logout solo lato client**
- `AuthService.logout()` è un no-op e il commento dichiara che il logout JWT è gestito lato client, senza blacklist o revoca.
- Azione: documentare la semantica stateless e valutare refresh token/revoca se il prodotto richiede logout immediato su tutti i dispositivi.

**CFG-001 — Priorità alta, configurazione TLS/CORS permissiva**
- La configurazione base contiene `quarkus.tls.trust-all=true` e CORS con origine wildcard; la configurazione cloud eredita i valori base se non sovrascritti.
- Azione: rimuovere trust-all in produzione e limitare CORS ai domini effettivi; verificare i client esterni prima del rilascio.

### 12.2 Notifiche e device token

**NTF-001 — Priorità alta, ownership notifiche**
- `NotificationResource` è autenticata, ma le operazioni usano `userId` nel path senza confronto col principal.
- `markAsRead()` opera per notificationId e il Service non verifica che la notifica appartenga all'utente autenticato.
- Delete-all e read-all operano sull'userId passato dal client.
- Azione: legare ogni operazione al principal e verificare owner della notifica.

**NTF-002 — Priorità alta, ownership device token**
- `DeviceTokenResource.registerDeviceToken()` accetta `userId` dal DTO; lettura e deactivate-all accettano userId dal path; deactivate singolo usa il token.
- Non è dimostrato che il token appartenga all'utente autenticato. Il percorso di update di un token esistente non verifica il proprietario.
- Azione: derivare userId dal JWT, verificare ownership per update/deactivate e non consentire a un utente di gestire token di altri.

**NTF-003 — Priorità media, funzioni push parziali**
- `NotificationService.sendSystemAnnouncementNotification()` registra soltanto un log e non crea/invia notifiche.
- `FirebaseService` espone `initializeFirebase(String)`; nella ricognizione dei file non è stato individuato un bootstrap automatico. `NotificationService` invia push solo se `isInitialized()` è true.
- Azione: individuare o implementare bootstrap sicuro da secret store e testare invio FCM; in assenza di bootstrap, il flusso attuale può limitarsi alla persistenza DB.

### 12.3 PDF e diario atleta

**PDF-001 — Priorità alta, dati pubblici e escaping HTML**
- Il PDF pubblico valorizza `playerEmail` e il template la stampa; il CV condiviso può quindi esporre l'email anche se il profilo pubblico non prevede tale divulgazione.
- `generateHtmlTemplate()` inserisce campi del CV e contenuti utente nell'HTML senza escaping visibile.
- Azione: definire esplicitamente quali dati sono pubblici e fare escaping HTML contestuale prima di passarli a Playwright.

**PDF-002 — Priorità media, PDF privato incompleto**
- `buildPdfCvDTO()` valorizza nome, email, URL pubblico e shareToken con stringhe vuote; il template mostra quindi un nome placeholder e non produce un QR utile.
- Azione: caricare i dati effettivi del player e generare il QR solo se esiste un URL condivisibile autorizzato.

**JRN-001 — Priorità alta, ownership diario da legare al principal**
- `JournalResource` non dichiara `@Authenticated`/ruoli; le route ricevono `playerId` dal path.
- Alcuni metodi Service verificano che l'entry appartenga al playerId indicato, ma non confrontano quel playerId con il JWT; list/create usano direttamente l'ID ricevuto.
- Azione: derivare playerId dal principal e applicare ownership su tutte le operazioni.

**JRN-002 — Priorità media, contenuti personali nei log**
- `JournalService` usa `System.out.println` per stampare valori di checklist e contenuti del diario.
- Azione: rimuovere i log diagnostici o sostituirli con log strutturati privi di contenuti personali.

**PROFILE-001 — Priorità alta, endpoint profilo duplicati**
- `PlayerResource` e `AtletaResource` espongono percorsi differenti per leggere/modificare profili e immagini; `AtletaResource` include aggiornamento profilo e upload senza controllo di ownership visibile.
- Azione: identificare i consumer FE, convergere su un solo percorso e centralizzare policy/ownership.

## 13. Regole di sicurezza dell'audit

- Nessuna modifica al codice applicativo è stata effettuata da questo audit.
- Nessuna scrittura o modifica a database è stata eseguita.
- Nessuna conclusione runtime è dedotta dalla sola lettura dei sorgenti.
- La vecchia analisi video offline è esclusa dal perimetro del workout live e resta disciplinata dalla mappatura dedicata.


## 8. Gate di sicurezza pre-produzione

Tutti i rilievi `WF-003`, `WF-006` e `SF-001`–`SF-003` sono mantenuti nel backlog di sicurezza. Prima del rilascio pubblico dovranno essere completati almeno: autenticazione e ownership REST/WebSocket; verifica ruoli e registrazione; rotazione delle credenziali e delle chiavi eventualmente esposte nella cronologia Git; gestione dei segreti tramite ambiente/secret store; restrizione CORS e configurazione TLS; test automatici di autenticazione, autorizzazione, accesso incrociato fra utenti e upload/storage. Nessun rilievo è considerato risolto per il solo fatto che gli account correnti siano fittizi.


## Correzioni funzionali workout — analytics (21 dicembre 2026)

- **Hot/cold zones:** corretto il filtro che ignorava il `sessionId`. Il servizio ora verifica che la sessione appartenga al player richiesto e limita i risultati ai tiri di quella sessione; ordina i più recenti e applica il limite richiesto.
- **Test richiesti:** copertura unitaria per filtro sessione, distinzione MADE/non-MADE, limite e sessione non appartenente/non trovata.
- **Non incluso in questo intervento:** idempotenza `shotId` lato database (richiede colonna/indice e migrazione SQL applicata sul database corretto prima del deploy); contratto zone FE/BE, in corso di allineamento nel repository mobile.
- **Verifica:** modifica sorgente preparata; build Maven e test automatici devono ancora essere eseguiti localmente/CI. Non dichiarare la correzione validata finché la pipeline non è verde.


## Aggiornamento workout analytics e FE (21 dicembre 2026)

- Hot/cold zones: il servizio verifica l'associazione sessione/player e filtra i tiri sulla sola sessione richiesta, ordinati dal più recente e limitati al numero richiesto.
- Aggiunti test unitari per hot/cold, limite, ordinamento e sessione non valida/non posseduta.
- Correzione contratti FE per `zones` e `hot/cold` registrata nel repository mobile.
- CI backend: esecuzione `Backend Tests` sul commit `3333adb77eeb93ef97bd9cb7cced3fa4fe819621` completata con esito `success`.
- Il backend offline `/api/analysis` e i relativi service/entity/repository sono ancora presenti nel branch: il FE è stato disconnesso, ma la dismissione BE non è stata eseguita in questa passata. Gli algoritmi `TrajectoryService` e `ShotMetricsService` restano da preservare/valutare per un eventuale porting FE.
- Idempotenza del `shotId` client non implementata: richiede una migrazione DB e cutover sul database corretto; non è stato eseguito alcun DDL/DML.
- I test mobile aggiunti non sono ancora stati eseguiti localmente; il workflow mobile è stato introdotto ma la sua prima esecuzione non risulta nei run GitHub consultati.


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

## Nuove funzionalità — tabellone partita e workout manuale (21 dicembre 2026)

**Branch:** `Validation-1.0`.

### Tabellone partita
- Implementati entity `GameMatch`, repository, service, resource REST e DTO di risposta dedicato.
- API `/api/game-matches`: creazione, elenco, dettaglio, aggiornamento completo, avvio/arresto cronometro ed eliminazione.
- Persistiti nomi squadre, punteggi, periodo, durata/tempo residuo, stato cronometro e falli distinti per squadra e per ciascuno dei quattro periodi.
- La lettura dello storico sincronizza il countdown lato backend, così il tempo residuo restituito non resta fermo al valore precedente.
- Test unitari: countdown aggiornato nello storico e arresto automatico del timer scaduto.

### Workout manuale
- Esteso `WorkoutSession` con `session_type` (`CAMERA` default, `MANUAL`).
- Esteso `ShotEvent` con `shot_value` opzionale; per le sessioni MANUAL il Service rifiuta eventi senza valore 2 o 3.
- L'eliminazione individuale di un tiro è consentita soltanto nelle sessioni MANUAL e ricalcola i totali sessione.
- Test unitari: valore tiro manuale mancante rifiutato e valore 3 accettato.

### Schema Neon
- Applicata la migrazione `V20261221__manual_workout_and_game_scoreboard.sql` al progetto `WillPlayIQ`, branch `production`, database `neondb`.
- La migrazione è stata prima provata su branch temporaneo Neon; verificate poi sul branch production le colonne `session_type` e `shot_value`, il check constraint, la tabella `game_matches` e il relativo indice.
- Il compute identificato dalla configurazione backend risulta associato allo stesso branch production.
- Il backend usa Hibernate `database.generation=validate`; non è configurato Flyway/Liquibase nel `pom.xml`. La migrazione è quindi stata applicata direttamente al database e non viene eseguita automaticamente all'avvio Render.

### Verifiche
- GitHub Actions backend, run `50895127033`, commit `df4ee30edcd18103f01cce81262927c0d6f65aa2`: job `Unit and Quarkus tests (JDK 17)` concluso con successo.
- Le verifiche CI non sostituiscono il collaudo REST end-to-end con l'app mobile.
- Restano da verificare runtime: ownership/autorizzazione, timer sotto richieste concorrenti, aggiornamento tabellone e statistiche manuali tramite API, avvio Render con Hibernate validation.
- Il servizio Render collegato a `Validation-1.0` ha auto-deploy `On Commit`: i push hanno generato deploy automatici, non manuali. Il commit `a355373` è live (deploy `dep-dckovpgb9dns73a9rfl0`) e Quarkus è partito; non risultano log ERROR. È comparso un warning JPA `HHH000342` durante il recupero dei metadati JDBC. Il compute Neon è attivo e la query diretta sul branch production riesce, ma la connettività DB dall'app Render resta da confermare con uno smoke test API.