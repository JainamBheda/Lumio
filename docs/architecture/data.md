# Data

PostgreSQL is the only system of record. Hibernate validates the schema (`ddl-auto: validate`) and does not create tables. Flyway applies `backend/src/main/resources/db/migration`.

`V1__baseline.sql` records the starting schema version and creates no product tables.

Local connection defaults match Docker Compose:

- host `localhost`
- port `5432`
- database `lumio`
- user `lumio`

Override `LUMIO_DB_URL`, `LUMIO_DB_USERNAME`, and `LUMIO_DB_PASSWORD` outside local development. Do not commit real passwords.
