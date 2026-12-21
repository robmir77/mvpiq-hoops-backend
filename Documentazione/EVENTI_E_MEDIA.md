# Eventi e Media

**Branch di riferimento:** `Validation-1.0`  
**Stato:** implementazione FE/BE completata a livello sorgente; verifiche CI in corso per l'ultimo aggiornamento mobile. Build Android e prova su dispositivo non ancora eseguite.

## Eventi

### Funzionalità

- Creazione e modifica di eventi `PICKUP`, `TRAINING`, `TOURNAMENT`, `SOCIAL`.
- Inserimento del luogo usando una location esistente oppure creazione di un nuovo campetto/struttura con nome, indirizzo e città.
- Numero massimo di partecipanti, quota informativa in EUR e descrizione dei premi.
- Invito di utenti registrati tramite ricerca per username/nome. La ricerca è limitata agli utenti attivi; non esiste ancora un grafo generale degli amici, quindi non è un filtro esclusivo sui seguiti.
- Invito inserito nella chat di gruppo dell'evento, con notifica in-app e push tramite Firebase quando il servizio push è inizializzato.
- Apertura del dettaglio evento dal tap sulla notifica push o dalla notifica in-app.
- RSVP: `INVITED`, `GOING`, `MAYBE`, `NOT_GOING`; `WAITLISTED` indica la lista d'attesa.
- Quando i posti confermati raggiungono il limite, l'evento passa a `FULL`. Se la lista d'attesa è attiva, altri utenti possono accodarsi.
- Quando un partecipante lascia l'evento o cambia RSVP liberando un posto, viene promosso il primo utente in attesa in ordine di iscrizione.
- Quando l'organizzatore aumenta il limite, vengono promossi gli utenti in attesa fino a riempire i nuovi posti.
- La chat evento mostra i messaggi di invito e le adesioni; i partecipanti che abbandonano vengono rimossi dalla chat.

### Regole di visibilità

- Il feed degli eventi mostra soltanto eventi `PUBLIC`.
- Il dettaglio di un evento non pubblico è disponibile al creatore e agli utenti presenti tra gli invitati/partecipanti.
- La visibilità `FRIENDS`, se presente su record preesistenti, viene trattata come non pubblica: non è ancora collegata a un grafo generale degli amici.
- Quota e premi sono informazioni descrittive. Non è stato integrato un gateway di pagamento e non vengono incassate quote.

### Dati e API

La tabella `events` è estesa con `conversation_id`, `entry_fee_amount`, `entry_fee_currency`, `prize_description`, `allow_waitlist`. La tabella `event_participants` usa lo stato RSVP `WAITLISTED` e un indice FIFO per la promozione.

Route principali:
- `GET/POST /api/events`
- `GET/PUT/DELETE /api/events/{eventId}`
- `POST /api/events/{eventId}/join`
- `POST /api/events/{eventId}/invite`
- `PUT /api/events/{eventId}/rsvp`
- `DELETE /api/events/{eventId}/leave`
- `GET /api/events/{eventId}/participants`
- `GET/POST /api/event-locations`

La chat evento usa le tabelle esistenti `conversations`, `conversation_participants`, `messages`. Gli inviti e le promozioni dalla lista d'attesa usano i nuovi tipi notifica `EVENT_INVITATION`, `EVENT_WAITLIST_PROMOTED`, `EVENT_CANCELLED`.

## Media

### Funzionalità

- Sezione autonoma nel menu principale.
- Caricamento di video dalla libreria del dispositivo.
- Titolo, descrizione e scelta tra visibilità privata e pubblica.
- Elenco dei propri video e cancellazione dei propri contenuti.
- Feed Community dei video pubblici (massimo 100 elementi per richiesta).
- Apertura del video tramite URL firmato o pubblico nel visualizzatore di sistema.

La prima versione gestisce video, non immagini. Il picker mobile imposta una durata massima di selezione di 60 secondi; il backend applica il limite di 10 MB per file e il bucket privato applica lo stesso limite.

### Storage e privacy

- I nuovi video privati sono caricati nel bucket Supabase `private-videos`, configurato non pubblico. Il backend genera URL firmati con scadenza di 24 ore.
- I nuovi video pubblici sono caricati nel bucket `videos`, che resta pubblico.
- Il client non riceve la service key Supabase.
- `GET /api/videos/{athleteId}?requesterId=...` restituisce tutti i contenuti del proprietario quando il richiedente coincide; altrimenti restituisce solo contenuti pubblici.
- `GET /api/media/public` restituisce i contenuti pubblici.
- `PUT /api/media/{mediaId}` e `DELETE /api/media/{mediaId}` consentono la gestione del contenuto da parte del proprietario.

**Legacy da trattare prima di dati reali:** nel database esistono 23 record media storici con visibilità `PRIVATE`, ma senza `storage_bucket` e `storage_path`; il vecchio servizio li aveva caricati nel bucket pubblico `videos`. Non sono stati spostati automaticamente perché manca il path strutturato. I nuovi caricamenti privati sono invece collocati nel bucket privato. Prima di introdurre contenuti reali occorre migrare o eliminare quei 23 oggetti legacy.

## Migrazioni

- `V20261221_3__events_waitlist_prizes_chat.sql`: colonne evento, FK alla chat e indici della lista d'attesa.
- `V20261221_4__media_gallery_indexes.sql`: indici per raccolta e visibilità media.

Le due migration sono state applicate e verificate su un branch Neon di validazione. L'applicazione sul branch production è una fase operativa separata.

## Verifiche e limiti residui

- Backend: workflow GitHub Actions run 61 completato con successo.
- Mobile: workflow più recente da completare; i workflow precedenti hanno superato TypeScript e Jest prima degli ultimi aggiornamenti di navigazione notifiche/chat.
- Non è stata eseguita una build Android né una prova su Samsung S21 Ultra.
- Il deployment Render non è considerato verificato finché non viene eseguito uno smoke test API con accesso DB.
- I controlli identità/ownership seguono ancora il modello esistente del progetto basato su identificativi passati nelle route; il rafforzamento JWT/autorizzazioni resta nel backlog pre-produzione.
