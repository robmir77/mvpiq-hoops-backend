# Tabellone partita e workout manuale
**Branch:** `Validation-1.0` — **Stato:** backend iniziale implementato, non ancora compilato o testato.

## Tabellone
Il modello `GameMatch` conserva nomi delle squadre, punteggi, periodo, durata e tempo residuo, stato cronometro, falli per squadra e per ciascuno dei quattro periodi. API `/api/game-matches`: create/list/detail/full update, start/stop timer, delete. L'update completo consente correzione manuale dei dati.

## Workout manuale
Le sessioni riutilizzano `workout_sessions` e `shot_events`, con `session_type=MANUAL` e `shot_value=2|3`; `CAMERA` resta il default per compatibilità. Gli eventi manuali richiedono shotValue 2 o 3. Percentuali da calcolare su MADE / tentativi, separate per valore e complessive.

## Migrazione
`V20261221__manual_workout_and_game_scoreboard.sql` è additiva. Non è stata applicata a Neon/Render. Verificare il nome fisico della tabella player e l'esistenza del vincolo prima dell'applicazione.

## Verifiche e completamenti
- Compilazione Maven e test backend non ancora eseguiti.
- Verificare serializatione JPA delle risposte GameMatch e timer, incluse richieste concorrenti.
- Testare ownership, timer, correzioni, falli, periodo, sessione manuale, conteggi e percentuali.
- Implementare schermate, API client, navigazione, storico e test FE.
- Nessuna build o deploy eseguita.