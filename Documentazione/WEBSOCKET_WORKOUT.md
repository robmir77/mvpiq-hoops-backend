# WebSocket workout live

**Branch di riferimento:** `Validation-1.0`  
**Fonte:** `src/main/java/com/mvpiq/websocket/WorkoutLiveSocket.java`.  
**Stato:** comportamento descritto dal sorgente; test d'integrazione/concorrenza non individuati.

## 1. Endpoint

Il server dichiara:

```
/api/workouts/live/{sessionId}
```

All'apertura legge il parametro query `userId`. Se manca o non è un UUID valido, chiude la connessione con `VIOLATED_POLICY`. La Resource usa il valore per recuperare le statistiche associate alla sessione.

Nel codice esaminato non compare un'annotazione di autenticazione JAX-RS sul WebSocket. La presenza del parametro `userId` non equivale a una verifica di identità o ownership. La protezione dell'handshake e l'autorizzazione devono essere verificate nell'intera configurazione Quarkus e nel service.

## 2. Ciclo di vita

- `onOpen`: valida il parametro userId e registra la connessione.
- `onClose`: rimuove la connessione e l'associazione sessione/utente.
- `onError`: registra l'errore e rimuove le mappe.
- `onMessage`: riceve il testo dal client e lo scrive nel log; non interpreta né esegue comandi applicativi.

Il commento in `onMessage` cita ping o comandi futuri, ma l'implementazione attuale è soltanto logging.

## 3. Invio statistiche

### Broadcast schedulato

`broadcastStats()` è annotato `@Scheduled(every = "1s")`. Per ogni connessione aperta:
1. recupera userId dalla mappa;
2. chiama `WorkoutService.getRealtimeStats(sessionId, userId)`;
3. serializza `RealtimeStatsResponse`;
4. invia il JSON con `getAsyncRemote().sendText()`.

Il codice prova quindi un broadcast periodico con frequenza pianificata di un secondo; non garantisce un tempo di consegna esatto di un secondo né una latenza massima.

### Push manuale

È presente `pushStats(sessionId, stats)`, che invia direttamente una response alla connessione registrata. Il commento afferma che è usato da `WorkoutService` dopo ogni tiro, ma il call-site non è stato dimostrato nella ricognizione: non documentare il push immediato come comportamento garantito finché non viene verificato con ricerca completa e test.

## 4. Limite di una connessione per sessione

Le connessioni sono conservate in una mappa:

`Map<String, Session>`

La chiave è il sessionId, quindi una nuova connessione con lo stesso sessionId sostituisce il riferimento precedente. La chiusura o l'errore di una connessione rimuove la voce per quel sessionId.

Questo modello non rappresenta una collezione di client per sessione. Coach e atleta non possono essere considerati supportati contemporaneamente sulla base di questa implementazione; occorre una decisione architetturale e test di concorrenza prima di estendere il comportamento.

## 5. Rischi e verifiche aperte

- Verificare autenticazione dell'handshake e controllo ownership di sessionId/userId.
- Verificare la gestione di più client sulla stessa sessione.
- Verificare race fra sostituzione di connessione, `onClose` e `onError`.
- Verificare l'effettivo call-site di `pushStats()`.
- Verificare comportamento quando `getRealtimeStats()` fallisce o il client si disconnette.
- Definire payload/versionamento e semantica dei messaggi client se in futuro saranno interpretati.
- Aggiungere test di integrazione e concorrenza.

