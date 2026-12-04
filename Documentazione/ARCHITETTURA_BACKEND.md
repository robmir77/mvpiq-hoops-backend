# Architettura Backend — MVPiQ Hoops

**Branch di riferimento:** `Validation-1.0`  
**Stato:** descrizione dei componenti e dei flussi individuati nei sorgenti. Non equivale a una verifica runtime o di deployment.

## 1. Stack verificato

Dai file `pom.xml` e dai sorgenti:
- Java 17;
- Quarkus 3.8.3;
- Maven;
- Hibernate ORM con Panache;
- RESTEasy/JAX-RS con Jackson;
- PostgreSQL tramite JDBC;
- SmallRye JWT e security;
- WebSocket e scheduler Quarkus;
- librerie per Firebase, elaborazione immagini/video e componenti AI (fra cui DJL/ONNX e TensorFlow).

La configurazione concreta di database, storage, JWT e servizi esterni dipende dai profili e dalle variabili di ambiente. Non riportare credenziali o valori sensibili nella documentazione.

## 2. Struttura logica

Il codice segue prevalentemente una separazione per responsabilità:

| Area | Percorso | Responsabilità |
|---|---|---|
| REST resources | `src/main/java/com/mvpiq/resource/` | Espongono endpoint HTTP e delegano ai servizi |
| DTO | `src/main/java/com/mvpiq/dto/` | Modelli di request/response e trasferimento dati |
| Services | `src/main/java/com/mvpiq/service/` | Logica applicativa e coordinamento delle operazioni |
| Repositories | `src/main/java/com/mvpiq/repositories/` | Accesso e query sul database |
| Models | `src/main/java/com/mvpiq/model/` | Entità persistenti |
| Migrations | `src/main/java/com/mvpiq/migration/` | Evoluzione versionata dello schema |
| WebSocket | `src/main/java/com/mvpiq/websocket/` | Comunicazione live associata alle sessioni workout |
| Configuration | `src/main/resources/` | Configurazione Quarkus e risorse runtime |

La presenza di una classe in uno strato non dimostra da sola che sia raggiungibile da un flusso attivo: per ogni comportamento occorre seguire Resource, Service, Repository e relativi chiamanti.

## 3. Dominio workout

Il percorso workout è distinto dal vecchio sistema di analisi video.

### 3.1 Gestione sessioni e tiri

`WorkoutResource` espone le operazioni di sessione, pausa/ripresa/fine, lettura e registrazione dei tiri, calibrazione, invio frame singoli/batch, pose analysis e statistiche realtime.

`WorkoutService` contiene le operazioni di dominio e persistenza per sessioni, eventi tiro, calibrazione e frame. I dati dei tiri includono campi strutturati e dati JSONB come tracking e raw pose frames, secondo le entità e le migrazioni presenti.

Il backend riceve e persiste dati prodotti dal client. Non va descritto come responsabile dell'esecuzione dell'intera inferenza YOLO/MoveNet del workout live senza una call-chain che lo dimostri.

### 3.2 Contratti

Le route sono elencate in [API REST](API_REST.md). Request, response, enum, validazioni, parametri e status code devono essere documentati in un catalogo DTO dedicato e verificati direttamente nelle classi Java.

Il path corrente per il recupero della sessione attiva è `/api/workouts/sessions/active-session`; il commento nella Resource ricorda il vecchio path `/sessions/active`.

### 3.3 WebSocket workout

Il codice `WorkoutLiveSocket` gestisce apertura, chiusura, errori e ricezione messaggi per sessione. Il metodo `onMessage` attualmente registra il messaggio ricevuto; non costituisce un dispatcher di comandi client.

È presente un metodo schedulato `broadcastStats()` con intervallo di un secondo. È presente anche `pushStats(sessionId, stats)`; i chiamanti e il comportamento di invio immediato devono essere verificati prima di documentare garanzie di push dopo ogni tiro.

La gestione delle connessioni per sessione e la concorrenza sono oggetto di audit separato. Consultare il registro verifiche API/WebSocket nel repository mobile.

## 4. Analisi video legacy e componenti AI

Nel branch sono ancora presenti:
- `VideoAnalysisResource` e le route `/api/analysis/*`;
- `VideoAnalysisService`, `VideoAnalysisProcessor`, `VideoAnalysisFrameService` e `VideoAnalysisAIService`;
- `ShotAnalysisService`, `TrajectoryService`, `ShotMetricsService` e altri servizi AI in `service/ia`;
- entità e repository del dominio `VideoAnalysis*`.

Il flusso legacy di analisi offline riceve una lista di frame/file e collega l'elaborazione video a `ShotAnalysisService`. Questa pipeline non deve essere confusa con il percorso workout live.

È stata presa la decisione funzionale di eliminare integralmente l'analisi offline del tiro dal backend. Prima di cancellare codice, modelli, migrazioni o servizi occorre:
1. recuperare e valutare gli algoritmi di parabola e le metriche eventualmente utili;
2. verificarne formule, coordinate, unità e dipendenze;
3. progettare e testare l'eventuale trasferimento nel workout mobile;
4. mappare i chiamanti e distinguere i componenti condivisi;
5. pianificare la rimozione coordinata della feature mobile legacy e dei relativi endpoint/storage/dati;
6. verificare che workout live e API ancora usate restino invariati.

Il filtro presente in `KalmanBallFilterDTO` backend è un semplice aggiornamento posizione/velocità con guadagno fisso, non un Kalman matriciale completo. Non va trasferito automaticamente nel tracking mobile.

## 5. Persistenza e migrazioni

Le entità JPA e i repository descrivono il modello persistente. Le migrazioni SQL sono sotto `src/main/java/com/mvpiq/migration/`.

La documentazione del modello dati dovrà essere generata confrontando:
- annotazioni JPA e relazioni;
- repository e query;
- migration SQL in ordine;
- DTO che leggono/scrivono le entità;
- eventuali JSONB e convertitori.

Non assumere che una descrizione storica delle tabelle corrisponda esattamente allo schema corrente.

## 6. Test e limiti di verifica

Nel tree del branch sono stati individuati due test backend:
- `src/test/java/com/mvpiq/GreetingResourceTest.java`
- `src/test/java/com/mvpiq/GreetingResourceIT.java`

Questa è una ricognizione dei test versionati nel branch, non una dichiarazione che non esistano test esterni o verifiche manuali. La copertura automatica individuata è limitata e non prova i contratti di tutti gli endpoint, la persistenza reale, la pipeline AI o l'integrazione WebSocket.

## 7. Documenti correlati

- [Catalogo API REST](API_REST.md)
- [Indice documentazione backend](INDICE.md)
- [Registro verifiche e interventi](https://github.com/robmir77/mvpiq-hoops-mobile/blob/Validation-1.0/Documentazione/REGISTRO_VERIFICHE_E_INTERVENTI.md) nel repository mobile
