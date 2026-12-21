# Tabellone partita e workout manuale

**Branch:** `Validation-1.0`  
**Stato:** implementazione backend iniziale presente; pipeline backend precedente superata; ultima correzione al timer nello storico appena committata e in attesa di una nuova verifica CI. Migrazione applicata al database Neon `WillPlayIQ`, branch `production`, database `neondb` il 21/12/2026. Non dichiarare la funzionalità pronta per produzione prima del collaudo end-to-end.

## Tabellone

Il modello `GameMatch` conserva nomi delle squadre, punteggi, periodo, durata e tempo residuo, stato cronometro, falli per squadra e per ciascuno dei quattro periodi. API `/api/game-matches`: create/list/detail/full update, start/stop timer, delete. L'update completo consente correzione manuale dei dati.

La lettura dello storico sincronizza ora il tempo residuo di tutte le partite con cronometro attivo prima di restituirle, evitando che lo storico mostri un countdown non aggiornato.

## Workout manuale

Le sessioni riutilizzano `workout_sessions` e `shot_events`, con `session_type=MANUAL` e `shot_value=2|3`; `CAMERA` resta il default per compatibilità. Gli eventi manuali richiedono shotValue 2 o 3. Le statistiche devono calcolare MADE / tentativi, separate per valore e complessive.

## Database e migrazione

Migrazione applicata al progetto Neon `WillPlayIQ` (`small-thunder-05886554`), branch `production` (`br-tiny-bird-abfq3ih2`), database `neondb`. La migrazione è stata prima eseguita su un branch temporaneo Neon e verificata; poi applicata al branch `production`.

Verifiche post-applicazione: colonna `workout_sessions.session_type`, colonna `shot_events.shot_value`, vincolo `chk_shot_events_shot_value`, tabella `game_matches` e indice `idx_game_matches_player_created` presenti. La migrazione SQL versionata resta in `src/main/resources/db/migration/V20261221__manual_workout_and_game_scoreboard.sql`.

Il backend usa Hibernate `database.generation=validate`; nel `pom.xml` non risulta configurato Flyway/Liquibase. Quindi la migrazione è stata applicata direttamente a Neon e non viene eseguita automaticamente all'avvio Render. Lo schema è stato aggiornato prima del prossimo avvio dell'applicazione.

## Verifiche automatiche

- GitHub Actions backend: job `Unit and Quarkus tests (JDK 17)` concluso con successo sul commit precedente (run 50889557283).
- La correzione successiva alla sincronizzazione dello storico è stata committata, ma non ha ancora una pipeline associata verificata.
- Non è stato eseguito un test end-to-end con l'app mobile collegata al backend.

## Collaudo ancora necessario

- Verificare serializatione JPA delle risposte GameMatch e timer, incluse richieste concorrenti.
- Testare ownership, timer, correzioni, falli, periodo, sessione manuale, conteggi e percentuali.
- Testare avvio Render contro lo schema aggiornato e confermare Hibernate validation.
- Nessuna build/deploy Render è stata avviata in questa fase.
