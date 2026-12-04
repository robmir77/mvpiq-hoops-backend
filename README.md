# MVPiQ Hoops Backend

Backend Quarkus di MVPiQ Hoops. La documentazione tecnica è raccolta in [Documentazione/INDICE.md](Documentazione/INDICE.md).

## Documentazione

- [Indice documentazione](Documentazione/INDICE.md)
- [Architettura backend](Documentazione/ARCHITETTURA_BACKEND.md)
- [API REST](Documentazione/API_REST.md)
- [DTO e contratti workout](Documentazione/DTO_E_CONTRATTI_WORKOUT.md)
- [Modello dati e migrazioni](Documentazione/MODELLO_DATI_E_MIGRAZIONI.md)
- [WebSocket workout live](Documentazione/WEBSOCKET_WORKOUT.md)
- [AI e Computer Vision](Documentazione/AI_E_COMPUTER_VISION.md)
- [Sicurezza e configurazione](Documentazione/SICUREZZA_E_CONFIGURAZIONE.md)
- [Deployment e operatività](Documentazione/DEPLOYMENT_E_OPERATIVITA.md)

L'analisi storica contenuta in `ANALISI_BACKEND.md` è in fase di scomposizione e riallineamento. Non usarla come fonte autorevole per gli endpoint o per la pipeline AI live.

## Stack

- Java 17
- Quarkus 3.8.3
- Maven
- Hibernate ORM / Panache
- PostgreSQL
- RESTEasy/JAX-RS, Jackson e SmallRye JWT

Le versioni effettive sono definite in `pom.xml`.

## Sviluppo

Avvio in dev mode:

```bash
./mvnw compile quarkus:dev
```

Build:

```bash
./mvnw package
```

Test:

```bash
./mvnw test
```

Build nativa (richiede toolchain compatibile):

```bash
./mvnw package -Pnative
```

La configurazione di database, storage, JWT e porta dipende dal profilo e dalle variabili d'ambiente effettivamente caricate. Consultare [Sicurezza e configurazione](Documentazione/SICUREZZA_E_CONFIGURAZIONE.md) prima di avviare o distribuire il servizio. Non inserire credenziali reali nei file versionati.

## Test e limiti

Nel branch `Validation-1.0` sono stati individuati due test versionati, entrambi relativi a `GreetingResource`. Non assumere una copertura automatica estesa dei domini REST, workout, AI o WebSocket senza aggiungere e verificare test specifici.

