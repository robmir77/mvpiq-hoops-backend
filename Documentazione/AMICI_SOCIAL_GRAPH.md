# Amici — Social Graph

**Branch:** `Validation-1.0`  
**Stato:** backend CI superata (run 66); schema e voce menu applicati e verificati su Neon production. Mobile CI in corso per l'ultimo aggiornamento. Non ancora provata su dispositivo.

## Funzionalità

- Ricerca e scoperta di profili pubblici attivi per username o nome visualizzato.
- Richiesta di amicizia, accettazione e rifiuto.
- Se due utenti si inviano reciprocamente una richiesta, l'amicizia viene accettata automaticamente.
- Elenco amici, richieste in ingresso e in uscita.
- Annullamento delle richieste inviate e rimozione di un amico.
- Blocco e sblocco utenti; il blocco rimuove anche un'eventuale amicizia/richiesta esistente e impedisce nuove richieste reciproche.
- Notifiche in-app e push per nuove richieste e accettazioni.
- Ricerca degli amici direttamente dal pannello "Invita amici" degli eventi.
- Voci Amici accessibili a PLAYER, TRAINER e ADMIN.

## Regole e privacy

- La scoperta mostra solo utenti attivi con profilo pubblico.
- Gli utenti privati non vengono esposti nei suggerimenti/ricerca Amici.
- Le relazioni sono memorizzate una sola volta per coppia, indipendentemente dalla direzione della richiesta.
- Le richieste rifiutate possono essere reinviate; le richieste pendenti e le amicizie già esistenti non vengono duplicate.
- Il blocco è direzionale nella gestione (chi blocca può sbloccare), ma impedisce richieste in entrambe le direzioni.

## API

- `GET /api/friends/{userId}`
- `GET /api/friends/{userId}/requests/incoming`
- `GET /api/friends/{userId}/requests/outgoing`
- `GET /api/friends/{userId}/suggestions?q=...`
- `GET /api/friends/{userId}/blocked`
- `POST /api/friends/{userId}/requests`
- `POST /api/friends/{userId}/requests/{requesterId}/accept`
- `POST /api/friends/{userId}/requests/{requesterId}/decline`
- `DELETE /api/friends/{userId}/requests/{targetId}`
- `DELETE /api/friends/{userId}/{friendId}`
- `POST/DELETE /api/friends/{userId}/blocked/{blockedId}`

## Database

Migration `V20261221_5__friends_graph.sql`: tabelle `user_friendships` e `user_blocks`, vincoli univoci e di coerenza, indici per richieste e amicizie, voce menu e permessi. Applicata su Neon production; verificate entrambe le tabelle, i sei indici e i permessi per PLAYER, TRAINER e ADMIN.

## Limiti

L'applicazione segue il modello identità già esistente (userId passato dalle route). Il rafforzamento dell'identità lato server/JWT resta nel backlog di sicurezza pre-produzione. I suggerimenti iniziali sono basati su profili pubblici e ricerca testuale; ranking per amici in comune, stessa squadra e partecipazioni ad eventi è un'estensione successiva.
