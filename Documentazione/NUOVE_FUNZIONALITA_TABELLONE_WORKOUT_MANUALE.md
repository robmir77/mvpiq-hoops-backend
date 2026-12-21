# Tabellone partita e workout manuale
**Branch:** `Validation-1.0` — **Stato:** modello e migrazione backend iniziali, non ancora collaudati.

## Tabellone
Il modello `GameMatch` conserva nomi delle squadre, punteggi, periodo, durata e tempo residuo, stato cronometro, falli per squadra e per ciascuno dei quattro periodi. Il client dovrà offrire correzione manuale e storico per atleta.

## Workout manuale
Le sessioni manuali riutilizzeranno `workout_sessions` e `shot_events`, con un discriminante `session_type=MANUAL` e `shot_value=2|3`; `CAMERA` resta il default per compatibilità con le sessioni esistenti. Percentuali calcolate come realizzazioni/tentativi, distinte per valore del tiro e complessive.

## Migrazione
`V20261221__manual_workout_and_game_scoreboard.sql` è additiva. Non è stata applicata a Neon/Render. Prima dell'applicazione verificare il nome fisico della tabella player e l'esistenza del vincolo shot_value per evitare collisioni.

## Da completare
API e service del tabellone, integrazione dei tiri manuali nel service esistente, DTO, test backend, schermate FE, navigazione, test FE e aggiornamento indice/analisi tecnica. Nessuna build o deploy è stata eseguita.