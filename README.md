# MVPiQ Hoops Backend

Backend Quarkus di MVPiQ Hoops.

## Documentazione centrale

Tutta la documentazione tecnica e funzionale, gli audit, le specifiche, il backlog e le verifiche sono mantenuti nel repository unico:

[ mvpiq-hoops-docs — indice generale ](https://github.com/robmir77/mvpiq-hoops-docs/blob/main/docs/INDEX.md)

Non duplicare documentazione tecnica in questo repository. Il codice, il POM, le configurazioni e le migration SQL restano le fonti autorevoli per il comportamento implementato.

## Stack

- Java e Quarkus (versioni effettive definite nel pom.xml)
- Maven
- Hibernate ORM / Panache
- PostgreSQL
- RESTEasy/JAX-RS e SmallRye JWT

## Sviluppo

```powershell
.mvnw.cmd compile quarkus:dev
.mvnw.cmd test
.mvnw.cmd package
```

La configurazione di database, storage, JWT e porta dipende dal profilo e dalle variabili d'ambiente caricate. Non inserire credenziali reali nei file versionati.
