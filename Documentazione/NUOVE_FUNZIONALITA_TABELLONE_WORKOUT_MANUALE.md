# Tabellone partita e workout manuale

**Branch:** `Validation-1.0`  
**Stato:** implementazione backend iniziale presente; test automatici backend superati, inclusi i nuovi test timer e shot value; migrazione applicata al database Neon `WillPlayIQ`, branch `production`, database `neondb` il 21/12/2026. Non dichiarare la funzionalità pronta per produzione prima del collaudo end-to-end.

## Tabellone

Il modello `GameMatch` conserva nomi delle squadre, punteggi, periodo, durata e tempo residuo, stato cronometro, falli per squadra e per ciascuno dei quattro periodi. API `/api/game-matches`: create/list/detail/full update, start/stop timer, delete. L'update completo consente correzione manuale dei dati.

La lettura dello storico sincronizza ora il tempo residuo di tutte le partite con cronometro attivo prima di restituirle, evitando che lo storico mostri un countdown non aggiornato.

## Workout manuale

Le sessioni riutilizzano `workout_sessions` e `shot_events`, con `session_type=MANUAL` e `shot_value=2|3`; `CAMERA` resta il default per compatibilità. Gli eventi manuali richiedono shotValue 2 o 3. Le statistiche devono calcolare MADE / tentativi, separate per valore e complessive.

## Database e migrazione

Migrazione applicata al progetto Neon `WillPlayIQ` (`small-thunder-05886554`), branch `production` (`br-tiny-bird-abfq3ih2`), database `neondb`. La migrazione è stata prima eseguita su un branch temporaneo Neon e verificata; poi applicata al branch `production`.

Verifiche post-applicazione: colonna `workout_sessions.session_type`, colonna `shot_events.shot_value`, vincolo `chk_shot_events_shot_value`, tabella `game_matches` e indice `idx_game_matches_player_created` presenti. Il compute collegato all'URL del backend è stato verificato e risulta associato proprio al branch `production`. La migrazione SQL versionata resta in `src/main/resources/db/migration/V20261221__manual_workout_and_game_scoreboard.sql`.

Il backend usa Hibernate `database.generation=validate`; nel `pom.xml` non risulta configurato Flyway/Liquibase. Quindi la migrazione è stata applicata direttamente a Neon e non viene eseguita automaticamente all'avvio Render. Lo schema è stato aggiornato prima del prossimo avvio dell'applicazione.

## Verifiche automatiche

- GitHub Actions backend: job `Unit and Quarkus tests (JDK 17)` concluso con successo sul commit `df4ee30edcd18103f01cce81262927c0d6f65aa2` (run 50895127033).
- Aggiunti test unitari per il countdown sincronizzato nello storico e per la validazione del valore 2/3 dei tiri manuali.
- Non è stato eseguito un test end-to-end con l'app mobile collegata al backend.

## Collaudo ancora necessario

- Verificare serializatione JPA delle risposte GameMatch e timer, incluse richieste concorrenti.
- Testare ownership, timer, correzioni, falli, periodo, sessione manuale, conteggi e percentuali.
- Testare avvio Render contro lo schema aggiornato e confermare Hibernate validation.
- Il servizio Render collegato a `Validation-1.0` ha auto-deploy `On Commit`: i push hanno quindi generato deploy automatici (non manuali). Al momento della verifica, il commit `e86bd58` era live e il commit `a355373` era in build; la revisione più recente include il codice applicativo e i test descritti qui.
