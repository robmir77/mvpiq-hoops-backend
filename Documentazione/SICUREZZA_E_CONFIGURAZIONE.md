# Sicurezza e configurazione — Backend

**Branch di riferimento:** `Validation-1.0`  
**Stato:** backlog sicurezza pre-produzione. Ricognizione statica; hardening e rotazioni rinviati alla fase immediatamente precedente il rilascio pubblico. Non è una certificazione di sicurezza né un audit di deployment.

## Decisione e perimetro temporale

Al 21 dicembre 2026 MVPiQ Hoops è in sviluppo/validazione, non contiene dati reali e gli account presenti sono fittizi. Su decisione del progetto, le attività di sicurezza di questo documento sono mantenute nel backlog e non vengono eseguite nella fase corrente. Prima della produzione, o prima di caricare dati reali/esporre pubblicamente i servizi, il backlog dovrà essere riaperto e completato integralmente. La decisione di rinvio non rende sicure le configurazioni attuali e non costituisce una deroga valida per la produzione.


## 1. File di configurazione individuati

- `src/main/resources/application.properties`
- `src/main/resources/application_local.properties`
- `src/main/resources/application_cloud.properties`
- `src/main/resources/META-INF/resources/application_neon.properties`
- `src/main/resources/privateKey.pem`
- `src/main/resources/publicKey.pem`

La selezione del profilo e il comportamento effettivo in ciascun ambiente devono essere verificati sui comandi di avvio e sull'ambiente di deployment. La presenza di un file di profilo non dimostra che venga caricato in un particolare ambiente.

## 2. Credenziali e chiavi

La ricognizione ha rilevato configurazioni versionate che contengono valori sensibili o riferimenti a credenziali, fra cui connessione database, storage e chiavi di firma/verifica.

**Non copiare né riportare i valori di questi file in documentazione, issue, log o esempi.** Trattare le credenziali già committate come potenzialmente esposte:
1. ruotare le credenziali presso i rispettivi provider;
2. sostituire i valori statici con variabili d'ambiente o secret store;
3. verificare quali profili e processi leggono ciascuna variabile;
4. controllare che le credenziali non vengano stampate nei log;
5. ricordare che rimuovere un valore dal file corrente non lo elimina dalla cronologia Git.

La gestione delle chiavi JWT richiede una procedura specifica di rotazione e distribuzione della chiave pubblica. Non rimuovere o sostituire i file PEM senza aver verificato il sistema di emissione e validazione dei token.

## 3. Impostazioni permissive rilevate

Nei file `application.properties`, `application_local.properties` e `application_neon.properties` sono presenti:
- CORS abilitato;
- origine wildcard (`*`);
- `quarkus.tls.trust-all=true`.

Queste impostazioni sono permissive. Non si può concludere dalla sola presenza nei file se siano attive in produzione, ma non devono essere considerate sicure per un ambiente pubblico senza verifica e restrizione esplicita.

Nel profilo cloud esaminato non sono state trovate le stesse righe CORS/TLS; questo non prova da solo che la configurazione effettiva sia sicura, perché possono intervenire altre proprietà, variabili o componenti infrastrutturali.

## 4. Differenze di configurazione osservate

| File | Porta dichiarata | Nota |
|---|---:|---|
| `application.properties` | 8082 | Configurazione base; CORS wildcard e trust-all presenti |
| `application_local.properties` | 8082 | Configurazione locale; CORS wildcard e trust-all presenti |
| `application_cloud.properties` | `${PORT:8080}` | Porta demandata alla variabile `PORT`; generazione schema impostata a `none` |
| `META-INF/resources/application_neon.properties` | 8081 | File collocato in una directory risorse web; verificare se sia davvero un profilo Quarkus caricato |

La collocazione di `application_neon.properties` sotto `META-INF/resources` è insolita per un file di configurazione Quarkus. Non va assunto che venga caricato come profilo senza una prova di avvio.

## 5. Autenticazione e autorizzazione

Le Resource utilizzano annotazioni quali `@Authenticated`, `@RolesAllowed` e `@PermitAll`. La loro applicazione è specifica per classe/metodo: non dedurre che tutte le route abbiano la stessa policy.

Per ogni endpoint documentare:
- autenticazione richiesta;
- ruoli ammessi;
- controllo di ownership sul parametro user/player/session;
- gestione token scaduti e refresh;
- differenza fra endpoint pubblici e protetti.

La sola presenza di un `userId` in query non costituisce una prova di autorizzazione corretta.

## 6. Backlog obbligatorio pre-produzione

Le seguenti attività sono rinviate, non chiuse:


- Identificare i valori sensibili presenti nella cronologia Git e completare la rotazione.
- Mappare i profili effettivamente usati nei deployment.
- Verificare CORS, TLS e trust store per ciascun ambiente.
- Verificare la gestione e la rotazione delle chiavi JWT.
- Controllare i controlli di ownership in tutti i service esposti da Resource.
- Verificare upload, storage e permessi degli oggetti.
- Confermare che nessun segreto venga incluso in artefatti distribuiti o log.

