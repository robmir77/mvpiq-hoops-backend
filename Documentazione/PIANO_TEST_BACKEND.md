# Piano test backend

## Scopo

Costruire una suite automatica affidabile per il backend MVPiQ Hoops, che protegga le regole applicative, i contratti FE/BE, la persistenza e soprattutto i flussi workout live durante il refactoring.

La fonte del codice è il branch `Validation-1.0`. Questo piano non autorizza test distruttivi o modifiche al database remoto di produzione.

## Regole

- I test devono essere deterministici, ripetibili e indipendenti dai servizi esterni.
- Nessun test deve usare Neon/Supabase/Firebase/Ollama di produzione o credenziali reali.
- I test d'integrazione con PostgreSQL devono usare un database isolato (ad esempio Testcontainers, se compatibile con l'ambiente CI) oppure un servizio PostgreSQL dedicato ai test.
- I test devono verificare comportamenti osservabili e casi limite, non dettagli implementativi fragili.
- Ogni correzione di bug dovrebbe aggiungere un test di regressione.
- I test per la vecchia analisi video offline sono esclusi dalla nuova copertura destinata al prodotto; i flussi legacy saranno testati solo quanto serve a dismetterli in sicurezza.
- La pipeline workout live, i dati workout e i servizi media condivisi devono essere preservati e coperti.
- Non dichiarare una verifica superata se non è stato eseguito il comando corrispondente; registrare separatamente audit statici, test locali, CI e verifiche runtime.

## Baseline verificata

Riferimento: branch `Validation-1.0`, audit del repository e output locale condiviso il 21 dicembre 2026.

| Voce | Esito |
|---|---|
| Sorgenti Java in `src/main` | 265 compilati con Java release 17 nell'esecuzione locale |
| Classi Java di test | 5 dopo l'aggiunta di `DatabaseConnectivityTest` (esecuzione da confermare) |
| Test eseguiti nell'ultima esecuzione locale condivisa (`mvn clean test`) | 13 |
| Test superati nell'ultima esecuzione locale condivisa | 13 |
| Test falliti / errori / saltati | 0 / 0 / 0 |
| `GreetingResourceTest` | Verificato: GET `/mvpiq`, HTTP 200 e body `Hello RESTEasy` |
| `GreetingResourceIT` | Classe template `@QuarkusIntegrationTest`; non eseguita da `mvn clean test` |
| Configurazione test dedicata | Datasource parametrizzato via variabili ambiente; URL Neon impostato nella sessione PowerShell. Connessione JDBC locale non ancora provata: i test correnti non interrogano il DB |
| CI | Workflow `backend-tests.yml` su push/PR/manuale per `Validation-1.0`, con PostgreSQL 17 effimero; esito GitHub Actions non ancora verificato |

Il POM configura Surefire e Failsafe. La proprietà `skipITs` è impostata a `true`; il comportamento effettivo dei test IT va verificato con un'esecuzione Failsafe controllata, dopo aver preparato un profilo test isolato.

## Architettura della suite

### Livello 1 — Unit test

JUnit 5 e Mockito (`quarkus-junit5-mockito`), con test unitari senza avvio del runtime quando non necessario.

Copertura prevista:
- regole di business e calcoli puri;
- validazione, mapping e conversione DTO;
- transizioni di stato e gestione errori;
- algoritmi e servizi workout live lato backend, solo dove esiste logica effettivamente eseguita dal BE.

### Livello 2 — Service test

Servizi Quarkus con dipendenze simulate:
- workout e shot events;
- autenticazione, autorizzazione e ownership;
- progressi, achievement e ranking;
- subscription/limiti;
- notifiche e storage tramite adapter simulati.

I test devono verificare anche rollback e assenza di side effect quando un'operazione fallisce.

### Livello 3 — Persistence/integration test

Con PostgreSQL isolato:
- repository e query;
- mapping delle entità, relazioni e converter;
- vincoli e transazioni;
- migration SQL e compatibilità dello schema.

Non usare il database Neon collegato all'applicazione reale.

### Livello 4 — REST e WebSocket

- endpoint REST: status, payload, validazione, errori, sicurezza e ownership;
- contratti request/response confrontati con il client mobile;
- WebSocket workout: connessione, autorizzazione, messaggi, gestione sessione e disconnessione.

### Livello 5 — End-to-end

Flussi prioritari:
1. autenticazione e profilo;
2. avvio e completamento workout;
3. invio e persistenza degli eventi/risultati workout;
4. lettura dello storico e sincronizzazione;
5. autorizzazioni tra utenti e ruoli.

## Matrice iniziale delle priorità

| ID | Area | Cosa proteggere | Priorità | Stato |
|---|---|---|---|---|
| TST-001 | Build/test harness | profilo test, isolamento configurazione, Surefire/Failsafe | P0 | Parziale: configurazione isolata e workflow push/PR aggiunti, esecuzione da verificare |
| TST-002 | Workout | regole e transizioni di WorkoutSession/WorkoutService | P0 | Parziale: 12 test unitari aggiunti; nell'ultima esecuzione locale 12/12 superati |
| TST-003 | Workout REST | contratti e autorizzazioni WorkoutResource | P0 | Da analizzare |
| TST-004 | Shot events | validazione, persistenza e collegamento alla sessione | P0 | Da analizzare |
| TST-005 | WebSocket live | handshake, ownership, messaggi e lifecycle | P0 | Da analizzare |
| TST-006 | Sicurezza | autenticazione, ruoli, ownership e accesso negato | P0 | Da analizzare |
| TST-007 | Persistence | repository, converter, transazioni e migration | P1 | Da analizzare |
| TST-008 | DTO/contratti | serializzazione e compatibilità mobile | P1 | Da analizzare |
| TST-009 | Subscription | limiti e casi di superamento quota | P1 | Da analizzare |
| TST-010 | Gamification | progressi, achievement e ranking | P1 | Da analizzare |
| TST-011 | Media/storage | adapter e riferimenti media condivisi | P1 | Da analizzare |
| TST-012 | External services | Firebase, Supabase, Ollama e client HTTP simulati | P2 | Da analizzare |
| TST-013 | Legacy video offline | test minimi per dismissione coordinata, poi rimozione | P2 | In dismissione |

Le priorità sono iniziali: verranno aggiornate dopo la lettura delle implementazioni e dei contratti FE. Non implicano che ogni area abbia già un comportamento validato.

## Test aggiunti nel branch

- \`WorkoutEntityDefaultsTest\`: 4 test JUnit puri per i default del builder di \`WorkoutSession\`, \`WorkoutFrameData\` e \`ShotEvent\`, e per l'aggiornamento di \`updatedAt\` in \`WorkoutSession.preUpdate()\`.
- \`WorkoutServiceTest\`: 8 test unitari isolati per pausa, ripresa, completamento sessione, transizioni non valide, sessione inesistente e calcolo delle statistiche workout (percentuale, medie, streak, zone e sessione vuota). I repository sono simulati con Mockito; nessun database viene usato.
- Le entità interessate usano ora \`@Builder.Default\` per i campi con inizializzazioni che devono sopravvivere al builder.
- Aggiunta dipendenza di test \`quarkus-junit5-mockito\` per simulare repository e dipendenze senza avviare un database.
- La configurazione \`src/test/resources/application.properties\` evita di ereditare l'URL del database di produzione e reindirizza le integrazioni esterne a endpoint locali fittizi. Il datasource di test è configurato su \`127.0.0.1:5433/mvpiq_test\`, con pool iniziale/minimo a zero e senza creazione/validazione automatica dello schema.
- Aggiunto workflow \`.github/workflows/backend-tests.yml\`: esegue \`mvn clean test\` su push, pull request e avvio manuale del branch \`Validation-1.0\`, con JDK 17.
- **Prima esecuzione locale (21/12/2026):** 13 test totali, 12 superati e 1 fallito. `GreetingResourceTest` è passato ma Hibernate ha tentato una connessione a `127.0.0.1:5433`, non disponibile; questo non costituisce una verifica d'integrazione DB. Il fallimento `WorkoutServiceTest.realtimeStatsHandlesSessionWithoutShotsOrStartTime` era un confronto `BigDecimal.equals` sensibile alla scala (`0` vs `0.00`), non una discrepanza numerica. Correzione del test con `compareTo` e nuovo puntamento parametrico sono registrati nel commit successivo; esito da confermare con una seconda esecuzione.

## Database Neon dedicato ai test

Creato il branch Neon `test-backend` nel progetto esistente, figlio di `production`, con compute minimo 0.25 CU. ID branch: `br-polished-resonance-aby7zmfa`. Il branch eredita una fotografia copy-on-write dei dati di produzione al momento della creazione: è isolato dalle scritture su production, ma i dati iniziali non sono anonimizzati. Non usarlo per test distruttivi o con dati personali reali; prima di una suite d'integrazione che scriva dati occorre predisporre dati sintetici e una strategia di pulizia sul solo branch test.

Host di connessione applicativo (pooler): `ep-cool-bird-abilbofo-pooler.eu-west-2.aws.neon.tech`, database `neondb`, SSL richiesto. Il puntamento locale usa variabili d'ambiente e non inserisce password o URL completi nel repository. La CI resta indipendente da Neon e usa un PostgreSQL 17 temporaneo.

## Sequenza di realizzazione

1. **Inventario e harness**: verificare dipendenze, profili, configurazione test e workflow CI; definire convenzioni e fixture.
2. **Workout e sicurezza**: unit/service test sulle regole centrali e test REST sui casi essenziali.
3. **Persistence**: predisporre PostgreSQL di test e verificare repository, converter, migration e transazioni.
4. **WebSocket**: test d'integrazione dei messaggi e del ciclo di vita della sessione.
5. **Contratti e domini secondari**: API mobile, subscription, gamification, media e notifiche.
6. **CI e regressione**: eseguire test su push/PR, mantenere report e soglie di qualità ragionevoli.
7. **Manutenzione**: aggiornare questa matrice a ogni intervento significativo.

## Comandi di riferimento

- Unit e test Quarkus: `mvn clean test`
- Verifica package: `mvn clean verify` (solo dopo aver configurato il profilo e l'ambiente d'integrazione)
- Esecuzione Failsafe: da definire in modo esplicito dopo aver verificato `skipITs` e i requisiti dell'integrazione.

Non lanciare `mvn verify` contro servizi o database reali come scorciatoia per rendere verdi i test.

## Registro delle evidenze

| Data | Verifica | Ambiente | Esito |
|---|---|---|---|
| 2026-12-21 | Prima esecuzione `mvn clean test` | Locale, Windows 11, Oracle JDK 17.0.12 | 12/13 superati; 1 fallimento per confronto BigDecimal con scala diversa; precedente URL localhost:5433 non disponibile |
| 2026-12-21 | Seconda esecuzione `mvn clean test` | Locale, Windows 11, Oracle JDK 17.0.12 | BUILD SUCCESS; 13 test, 0 failure, 0 errors, 0 skipped. `GreetingResourceTest` 1/1; `WorkoutEntityDefaultsTest` 4/4; `WorkoutServiceTest` 8/8. Output fornito dall'utente. Il test Quarkus ha avviato l'app e verificato HTTP, ma non prova una connessione JDBC a Neon. |
| 2026-12-21 | Inventario statico codice | GitHub, `Validation-1.0` | 31 REST resource, 39 classi `*Service`, 42 repository individuati dal nome file |
| 2026-12-21 | Configurazione test | GitHub, `Validation-1.0` | Datasource parametrizzato via `MVPIQ_TEST_JDBC_URL`, `MVPIQ_TEST_DB_USERNAME`, `MVPIQ_TEST_DB_PASSWORD`; Hibernate `database.generation=none`; endpoint esterni fittizi |
| 2026-12-21 | CI test | GitHub Actions, `Validation-1.0` | Workflow push/PR/manuale con PostgreSQL 17 service container; esito CI da verificare |

## Limiti attuali

- L'inventario è statico e basato sui percorsi del repository; non equivale a copertura test.
- Il numero di classi di servizio è basato sul suffisso del nome file, non su una classificazione semantica completa.
- La suite locale precedente è verde (13 test). `DatabaseConnectivityTest` è stato aggiunto per verificare JDBC, ma deve ancora essere eseguito dal PC; non è ancora verificata la persistenza applicativa.
- Neon `test-backend` è stato verificato separatamente tramite query read-only `SELECT 1`, che ha restituito database `neondb`, ruolo `neondb_owner`, PostgreSQL 17.12. Questa verifica è stata eseguita tramite il connettore Neon, non dal PC dell'utente.
- Il workflow CI usa PostgreSQL 17 service container; non è ancora stato osservato un run GitHub Actions completato.
- Le warning Lombok `@Builder` e la relocation della dipendenza REST Client restano non bloccanti e da trattare separatamente.
- La suite attuale non prova il corretto funzionamento di tutte le API o dei flussi di produzione.


## Stato ultima esecuzione locale (21/12/2026)

L'utente ha eseguito `mvn clean test` dopo il pull del commit `8422642` e l'impostazione delle tre variabili ambiente Neon. Esito: `BUILD SUCCESS`, 13 test, 0 fallimenti, 0 errori, 0 saltati; durata 3:22. Il log non mostra un handshake JDBC né query sul database: con `quarkus.hibernate-orm.database.generation=none` e test correnti, il passaggio a Neon non è ancora esercitato dai test. La query read-only eseguita separatamente tramite Neon sul branch `test-backend` ha confermato che il branch risponde a `SELECT 1`.


## Test JDBC di connettività

Aggiunto `DatabaseConnectivityTest` (`@QuarkusTest`): inietta il datasource Quarkus configurato nel profilo test, apre una connessione JDBC ed esegue esclusivamente `SELECT 1`. Verifica che la connessione sia valida e che la query restituisca una sola riga con valore 1. Non esegue DDL, DML, migration o pulizia dati.

- **Locale:** legge `MVPIQ_TEST_JDBC_URL`, `MVPIQ_TEST_DB_USERNAME` e `MVPIQ_TEST_DB_PASSWORD`; l'utente deve impostarle nella sessione PowerShell puntando al branch Neon `test-backend`.
- **GitHub Actions:** il workflow imposta esplicitamente le stesse variabili verso il servizio PostgreSQL 17 effimero del job. Non usa Neon né segreti remoti.
- **Sicurezza operativa:** il branch Neon `test-backend` è una copia copy-on-write della produzione e contiene dati copiati non anonimizzati. Questo test è limitato a `SELECT 1`; non usarlo come destinazione per test che scrivono o cancellano dati.

### Evidenze del test JDBC

| Data | Verifica | Ambiente | Esito |
|---|---|---|---|
| 2026-12-21 | Implementazione statica di `DatabaseConnectivityTest` e configurazione esplicita CI | GitHub, `Validation-1.0` | Codice aggiunto; esecuzione locale e run CI ancora da eseguire. Nessuna prova JDBC dal PC è ancora disponibile. |

Il prossimo controllo locale è `mvn clean test` con le tre variabili ambiente valorizzate per Neon `test-backend`. L'esito del nuovo test deve essere letto nel report Surefire e nel log; non basta che gli altri test siano verdi. La successiva verifica CI deve essere osservata in GitHub Actions. Un successo `SELECT 1` prova la connettività e l'esecuzione SQL di base, non la compatibilità dello schema o delle migration.


### Esito esecuzione JDBC locale — 2026-12-21

Eseguito dall'utente su Windows 11, branch locale `Validation-1.0`, con `mvn clean test` dopo il pull del commit `83b90f9`.

- `DatabaseConnectivityTest`: 1 test superato, 0 failure, 0 error.
- `GreetingResourceTest`: 1 superato.
- `WorkoutEntityDefaultsTest`: 4 superati.
- `WorkoutServiceTest`: 8 superati.
- Totale: **14 test, 0 failure, 0 error, 0 skipped; BUILD SUCCESS**.
- Il test JDBC ha ottenuto una connessione valida e ha eseguito `SELECT 1` con esito atteso.
- In base alle variabili d'ambiente Neon configurate nella sessione PowerShell prima dell'esecuzione, il test verifica il collegamento al branch Neon `test-backend`. La password non viene registrata nella documentazione.
- Durata complessiva riportata da Maven: 6:39.

**Limiti:** questa prova conferma la connettività JDBC e una query SQL elementare; non verifica schema, migration, mapping ORM o operazioni di persistenza applicativa. Restano inoltre da osservare l'esecuzione CI e da analizzare il warning Hibernate relativo a `JsonbConverter`, `RawPoseFrameConverter` e `PanacheEntity`, che non ha impedito il superamento dei test.
