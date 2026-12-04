# Documentazione MVPiQ Hoops Backend

Questa directory raccoglie la documentazione tecnica del backend. I sorgenti del branch `Validation-1.0`, le configurazioni e le migrazioni versionate sono le fonti autorevoli.

## Documenti canonici

I seguenti documenti sono previsti dal refactoring e saranno aggiunti dopo la verifica puntuale dei relativi sorgenti. Non considerarli ancora disponibili:

| Documento previsto | Contenuto | Stato |
|---|---|---|
| [Architettura backend](ARCHITETTURA_BACKEND.md) | Strati applicativi, componenti e flussi effettivi | Prima versione verificata sui sorgenti |
| [Sicurezza e configurazione](SICUREZZA_E_CONFIGURAZIONE.md) | Profili, credenziali, CORS, TLS e JWT | Prima ricognizione; hardening non eseguito |
| [API REST](API_REST.md) | Inventario delle route dichiarate dalle Resource | Prima versione; payload e permessi da completare |
| [DTO e contratti workout](DTO_E_CONTRATTI_WORKOUT.md) | Request, response e contratti del dominio workout | Prima versione; confronto mobile ancora aperto |
| `DTO_E_CONTRATTI.md` | Contratti degli altri domini applicativi | Da redigere |
| [Modello dati e migrazioni](MODELLO_DATI_E_MIGRAZIONI.md) | Entità principali, workout e migration SQL | Prima versione; ER completo e schema remoto da verificare |
| [WebSocket workout live](WEBSOCKET_WORKOUT.md) | Connessioni, messaggi, broadcast e limiti | Prima versione; test d'integrazione aperti |
| [AI e Computer Vision](AI_E_COMPUTER_VISION.md) | Pipeline offline legacy, algoritmi e limiti di validazione | Prima ricognizione; porting non implementato |
| `SICUREZZA_E_CONFIGURAZIONE.md` | Autenticazione, autorizzazione, CORS, TLS e gestione segreti | Da redigere |
| [Deployment e operatività](DEPLOYMENT_E_OPERATIVITA.md) | Build, container, profili, storage e workflow CI | Prima ricognizione; deploy remoto da verificare |

## Regole

- Non documentare endpoint o comportamenti dedotti dal nome di una classe.
- Distinguere le route presenti da quelle effettivamente chiamate dal client.
- Non presentare l'analisi offline del tiro come pipeline workout live.
- Non riprodurre credenziali, token, chiavi o valori segreti.
- Le istruzioni operative devono essere ricavate dai file di build e configurazione correnti.
- Ogni documento canonico deve essere completo e aggiornato (WALL-SAFE).

## Materiale precedente

Il documento [`ANALISI_BACKEND.md`](../ANALISI_BACKEND.md) e il catalogo API storico contenuto nel [README](../README.md) sono in fase di ricognizione. Non vanno considerati contratti API aggiornati finché non completato il confronto con le Resource, i DTO e il client mobile.

## Stato

Indice iniziale creato. I documenti canonici sono ancora da redigere; consultare il piano di refactoring nel repository mobile per la matrice comune e lo stato delle verifiche.
