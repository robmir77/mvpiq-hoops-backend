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
| Workout live — Resource/Service/Repository/Entity | Prima analisi statica eseguita; confronto mobile e test persistenza aperti |
| WebSocket workout | Prima analisi statica eseguita; autenticazione handshake e concorrenza da verificare |
| Autenticazione e ownership REST | Da verificare endpoint per endpoint |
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
**WF-003 — Priorità alta, sicurezza handshake da verificare**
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

1. Confrontare tutti i metodi workout e DTO con i call-site del mobile sul branch `Validation-1.0`.
2. Aggiungere test d'integrazione PostgreSQL per create/read/update/delete sessione, tiro, frame singolo/batch, calibrazione e pose analysis.
3. Verificare JSONB, converter raw pose, relazioni, cascade e rollback.
4. Testare ownership e ruoli REST con identità differenti.
5. Testare WebSocket: handshake, utente non proprietario, connessioni multiple, chiusura concorrente, errori e frequenza broadcast.
6. Validare con il prodotto la semantica delle statistiche (pause, heat zones, streak e ultimi tiri).
7. Solo dopo l'esito dei test, classificare ogni funzionalità come completa, parziale o incompleta e aprire interventi mirati.

## 7. Regole di sicurezza dell'audit

- Nessuna modifica al codice applicativo è stata effettuata da questo audit.
- Nessuna scrittura o modifica a database è stata eseguita.
- Nessuna conclusione runtime è dedotta dalla sola lettura dei sorgenti.
- La vecchia analisi video offline è esclusa dal perimetro del workout live e resta disciplinata dalla mappatura dedicata.
