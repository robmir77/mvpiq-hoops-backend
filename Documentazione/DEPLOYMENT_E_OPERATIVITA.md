# Deployment e operatività — Backend

**Branch di riferimento:** `Validation-1.0`  
**Stato:** ricognizione di Maven, Dockerfile, profili e workflow versionati. Non certifica un deployment remoto.

## 1. Build Maven

Il progetto usa Maven Wrapper e Java 17.

Comandi presenti/documentati nel repository:

```bash
./mvnw compile quarkus:dev
./mvnw test
./mvnw package
./mvnw package -Pnative
```

Per una build riproducibile usare il wrapper e la toolchain Java richiesta dal `pom.xml`. Il successo di `package` non dimostra l'integrazione con database, storage o servizi esterni.

## 2. Container principale

Il `Dockerfile` root:
1. usa Maven 3.9.6 con Eclipse Temurin 17 per la build;
2. esegue `mvn clean package -DskipTests`;
3. crea un'immagine runtime Temurin 17;
4. installa FFmpeg;
5. copia `target/quarkus-app/`;
6. espone la porta 8080 e avvia `quarkus-run.jar`.

**Attenzione:** la build Docker salta esplicitamente i test. Eseguire i test separatamente nella pipeline prima di pubblicare un'immagine.

Sono presenti anche Dockerfile Quarkus generati in `src/main/docker/` per JVM e native. Non confonderli con il Dockerfile root: usano immagini base, istruzioni e porte documentate in modo autonomo.

## 3. Profili e porte

Le configurazioni versionate mostrano valori differenti:
- `application.properties`: porta 8082;
- `application_local.properties`: porta 8082;
- `application_cloud.properties`: `${PORT:8080}`;
- `META-INF/resources/application_neon.properties`: porta 8081, ma la posizione del file è insolita e il suo caricamento come profilo Quarkus non è dimostrato.

Il Dockerfile root espone 8080. Prima del deployment verificare quale configurazione viene caricata e allineare porta applicativa, porta container e porta del provider.

## 4. Database e schema

Il profilo cloud versionato usa PostgreSQL e imposta `quarkus.hibernate-orm.database.generation=none`. La configurazione base usa `validate`.

Non dedurre che le migration SQL vengano applicate automaticamente: verificare il meccanismo che le esegue, il loro ordine e il comportamento durante il deploy. Non usare una configurazione che crea o modifica lo schema in produzione senza un piano controllato.

## 5. Storage e dipendenze esterne

Il profilo cloud contiene proprietà S3 configurate tramite variabili d'ambiente. Le configurazioni base fanno riferimento anche a storage, Firebase e client Ollama.

Le credenziali devono essere fornite da secret store o variabili d'ambiente sicure. Non usare i valori statici presenti nei file versionati; consultare [Sicurezza e configurazione](SICUREZZA_E_CONFIGURAZIONE.md).

FFmpeg è installato nel Dockerfile root perché il codice di analisi video legacy lo utilizza. La necessità di mantenerlo andrà rivalutata quando il dominio offline sarà rimosso, dopo l'audit delle dipendenze.

## 6. Workflow GitHub Actions

Il workflow `.github/workflows/maven-publish.yml`:
- si attiva alla creazione di una release;
- usa Ubuntu e JDK 17 Temurin;
- esegue `mvn -B package`;
- pubblica il package su GitHub Packages.

Il workflow non dimostra da solo che l'immagine Docker venga pubblicata o distribuita su un ambiente runtime.

## 7. Verifiche operative aperte

- Verificare il profilo effettivamente usato in ogni ambiente.
- Allineare porta app/container/provider.
- Spostare e ruotare i segreti versionati.
- Verificare la disponibilità e versione di FFmpeg nell'immagine runtime.
- Definire un gate di test prima del Docker build che salta i test.
- Verificare migrazioni database e rollback operativo.
- Verificare health check e probe del provider.
- Documentare il processo reale di deploy e rollback dopo averlo verificato sull'ambiente.

