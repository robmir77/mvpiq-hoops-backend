# Tabellone partita e workout manuale

**Branch:** `Validation-1.0`  
**Stato:** implementazione backend iniziale presente; test automatici backend superati nella pipeline GitHub Actions; migrazione applicata al database Neon `WillPlayIQ`, branch `production`, database `neondb` il 21/12/2026. Non dichiarare la funzionalità pronta per produzione prima del collaudo end-to-end.

## Tabellone

Il modello `GameMatch` conserva nomi delle squadre, punteggi, periodo, durata e tempo residuo, stato cronometro, falli per squadra e per ciascuno dei quattro periodi. API `/api/game-matches`: create/list/detail/full update, start/stop timer, delete. L'update completo consente correzione manuale dei dati.

## Workout manuale

Le sessioni riutilizzano `workout_sessions` e `shot_events`, con `session_type=MANUAL` e `shot_value=2|3`; `CAMERA` resta il default per compatibilità. Gli eventi manuali richiedono shotValue 2 o 3. Le statistiche devono calcolare MADE / tentativi, separate per valore e complessive.

## Database e migrazione

Migrazione applicata al progetto Neon `WillPlayIQ` (`small-thunder-05886554`), branch `production` (`br-tiny-bird-abfq3ih2`), database `neondb`. La migrazione è stata prima eseguita su un branch temporaneo Neon e verificata; poi applicata al branch `production`.

Verifiche post-applicazione: colonna `workout_sessions.session_type`, colonna `shot_events.shot_value`, vincolo `chk_shot_events_shot_value`, tabella `game_matches` e indice `idx_game_matches_player_created` presenti. La migrazione SQL versionata resta in `src/main/resources/db/migration/V20261221__manual_workout_and_game_scoreboard.sql`.

## Verifiche automatiche

- GitHub Actions backend: job `Unit and Quarkus tests (JDK 17)` concluso con successo (run 50889557283).
- Il test CI verifica compilazione/test previsti dal workflow; non sostituisce il collaudo API contro Neon.
- Non è stato eseguito un test end-to-end con l'app mobile collegata al backend.

## Collaudo ancora necessario

- Verificare serializatione JPA delle risposte GameMatch e timer, incluse richieste concorrenti.
- Testare ownership, timer, correzioni, falli, periodo, sessione manuale, conteggi e percentuali.
- Confermare che il meccanismo di migrazione configurato per Render applichi questa migration una sola volta e prima dell'avvio del backend.
- Nessuna build/deploy Render è stata avviata in questa fase.
