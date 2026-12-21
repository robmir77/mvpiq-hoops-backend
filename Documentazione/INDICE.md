# Documentazione MVPiQ Hoops Backend

I sorgenti del branch `Validation-1.0`, le configurazioni e le migration versionate sono le fonti autorevoli. I documenti descrivono ciò che è verificabile nel repository e distinguono le verifiche runtime ancora aperte.

## Documenti disponibili

| Documento | Ambito | Stato |
|---|---|---|
| [Architettura backend](ARCHITETTURA_BACKEND.md) | Strati applicativi, componenti e flussi | Prima versione verificata sui sorgenti |
| [API REST](API_REST.md) | Inventario delle route dichiarate dalle Resource | Prima versione; payload e permessi da completare |
| [DTO e contratti workout](DTO_E_CONTRATTI_WORKOUT.md) | Request, response e contratti workout | Prima versione; confronto mobile ancora aperto |
| [Modello dati e migrazioni](MODELLO_DATI_E_MIGRAZIONI.md) | Entità principali, workout e migration SQL | Prima versione; ER completo e schema remoto da verificare |
| [WebSocket workout live](WEBSOCKET_WORKOUT.md) | Connessioni, messaggi, broadcast e limiti | Prima versione; test d'integrazione aperti |
| [AI e Computer Vision](AI_E_COMPUTER_VISION.md) | Pipeline offline legacy, algoritmi e limiti di validazione | Prima ricognizione; porting non implementato |
| [Mappatura dipendenze analisi offline](MAPPATURA_DIPENDENZE_ANALISI_OFFLINE.md) | Grafo FE/BE, servizi, storage condiviso, modelli, dati e mismatch | Mappa statica approfondita; F0-01 e F0-04 parziali, F0-02 mappatura principale verificata, F0-03 Neon verificato in sola lettura e Supabase Storage non verificato (progetto INACTIVE) |
| [Piano di pulizia coordinata FE/BE](https://github.com/robmir77/mvpiq-hoops-mobile/blob/Validation-1.0/Documentazione/PIANO_PULIZIA_COORDINATA_FE_BE.md) | Sequenza condivisa per recupero algoritmi, dismissione offline e pulizia dei moduli legacy | Piano definito; Fase 0 aperta — verifiche 1 e 4 parziali, verifica 3 bloccata |
| [Piano test backend](PIANO_TEST_BACKEND.md) | Strategia, baseline, priorità e registro delle verifiche automatiche | Piano iniziale; inventario test esistente completato, copertura da costruire |\n| [Audit completezza implementazioni](AUDIT_COMPLETEZZA_IMPLEMENTAZIONI.md) | Verifica Resource-Service-Repository-DB-client, implementazioni parziali e test mancanti | In corso; prima analisi statica workout live e WebSocket |\n| [Sicurezza e configurazione](SICUREZZA_E_CONFIGURAZIONE.md) | Profili, credenziali, CORS, TLS e JWT | Backlog obbligatorio da completare prima della produzione |
| [Deployment e operatività](DEPLOYMENT_E_OPERATIVITA.md) | Build, container, profili, storage e workflow CI | Prima ricognizione; deploy remoto da verificare |

## Documenti ancora da completare

- `DTO_E_CONTRATTI.md`: contratti dei domini non-workout.
- Completamento dell'inventario API con parametri, media type, status code, payload e confronto con tutti i client mobile.
- ER diagram completo e verifica dello schema effettivo nei database.
- Verifica di tutte le policy di autenticazione, autorizzazione e ownership.
- Verifica dei processi di deployment e rollback sugli ambienti reali.

## Materiale storico

- [`ANALISI_BACKEND.md`](../ANALISI_BACKEND.md): documento monolitico mantenuto temporaneamente perché contiene materiale non ancora migrato e affermazioni da verificare.
- [`README_API_STORICO.md`](README_API_STORICO.md): copia conservativa del vecchio README con esempi request/response e note API da migrare o scartare dopo verifica.

Questi file non sono fonti autorevoli per endpoint, DTO, pipeline AI o configurazione. Il [README](../README.md) corrente è un documento operativo breve e rimanda a questo indice.

## Regole di manutenzione

- Non documentare endpoint o comportamenti dedotti dal nome di una classe.
- Distinguere le route presenti da quelle effettivamente chiamate dal client.
- Non presentare l'analisi offline del tiro come pipeline workout live.
- Non riprodurre credenziali, token, chiavi o valori segreti.
- Le istruzioni operative devono essere ricavate dai file di build e configurazione correnti.
- Ogni documento canonico deve essere completo e aggiornato (WALL-SAFE).


- [Dismissione analisi video offline](RIMOZIONE_ANALISI_VIDEO_OFFLINE.md) — componenti rimossi, algoritmi preservati e stato delle tabelle legacy.


- [Tabellone partita e workout manuale](NUOVE_FUNZIONALITA_TABELLONE_WORKOUT_MANUALE.md) — modello dati, API, migrazione e verifiche ancora aperte.


- [Eventi e Media](EVENTI_E_MEDIA.md) — inviti, chat evento, RSVP e lista d'attesa; raccolta video e feed pubblico, storage e limiti verificati.


- [Amici e Social Graph](AMICI_SOCIAL_GRAPH.md) — richieste, accettazione, scoperta profili pubblici, blocchi, notifiche e integrazione con gli inviti agli eventi.
