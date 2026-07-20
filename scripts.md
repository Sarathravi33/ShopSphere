# Postgres Setup Scripts — Native Install

This is the **actual, current** setup for ShopSphere's databases: your native Postgres
install (default port `5432`), already run and verified. `docker-compose.yml` defines no
Postgres service — `db/init/01-create-databases.sql` is a dormant leftover from an
earlier Dockerized-Postgres approach that was superseded by this one before any service
depended on it; it isn't part of the current setup path.

Role/database names match `.env` (`shopsphere_admin`, `POSTGRES_PORT=5432`) — every
service's config points here. The scripts below use the placeholder
`<PASSWORD_FROM_ENV>` wherever a password is needed — substitute the real
`POSTGRES_ADMIN_PASSWORD` value from your own `.env`; it's deliberately not written out
in this file.

Replace `postgres` in the connection commands below with whatever superuser name you
set when you installed Postgres, if it isn't the default.

---

## 1. DDL — create the role and databases

Run this **once**, connected as your native Postgres superuser.

```sql
-- 1a. Login role used by every ShopSphere service
CREATE ROLE shopsphere_admin WITH LOGIN PASSWORD '<PASSWORD_FROM_ENV>' CREATEDB;

-- 1b. One database per service that needs Postgres
-- (cart-service and notification-service use Redis only — neither needs one)
CREATE DATABASE catalog_db    OWNER shopsphere_admin;
CREATE DATABASE pricing_db    OWNER shopsphere_admin;
CREATE DATABASE inventory_db  OWNER shopsphere_admin;
CREATE DATABASE order_db      OWNER shopsphere_admin;
CREATE DATABASE payment_db    OWNER shopsphere_admin;
CREATE DATABASE shipping_db   OWNER shopsphere_admin;
CREATE DATABASE bulk_import_db OWNER shopsphere_admin;
CREATE DATABASE batch_db      OWNER shopsphere_admin;
```

**How to run it:** save the block above as `create-role-and-databases.sql` (anywhere
local — it's a one-time setup script, not part of the app) and run:

```bash
psql -U postgres -h localhost -p 5432 -f create-role-and-databases.sql
```

You'll be prompted for your native superuser's password (the one you set at install
time — **not** the ShopSphere role's password from `.env`; those are two different
credentials).

### 1c. DDL — per-database smoke-test table

Run once **per database**, connected as `shopsphere_admin` (proves the role can create
objects in each database it owns — not just that the database exists):

```sql
CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (
    id         SERIAL PRIMARY KEY,
    checked_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
```

Run once per database (works the same in PowerShell or bash — no shell loop syntax,
just seven repeated calls):

```
psql -h localhost -p 5432 -U shopsphere_admin -d catalog_db   -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d pricing_db   -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d inventory_db -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d order_db     -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d payment_db   -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d shipping_db  -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d bulk_import_db -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
psql -h localhost -p 5432 -U shopsphere_admin -d batch_db     -c "CREATE TABLE IF NOT EXISTS _shopsphere_healthcheck (id SERIAL PRIMARY KEY, checked_at TIMESTAMPTZ NOT NULL DEFAULT now());"
```

(enter the `POSTGRES_ADMIN_PASSWORD` value from `.env` when prompted — psql asks once per invocation)

---

## 2. DML — verify it worked

### 2a. Write a test row into every database

```sql
INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;
```

```
psql -h localhost -p 5432 -U shopsphere_admin -d catalog_db   -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d pricing_db   -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d inventory_db -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d order_db     -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d payment_db   -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d shipping_db  -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d bulk_import_db -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
psql -h localhost -p 5432 -U shopsphere_admin -d batch_db     -c "INSERT INTO _shopsphere_healthcheck DEFAULT VALUES;"
```

### 2b. Read the test row back from every database

```sql
SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;
```

```
psql -h localhost -p 5432 -U shopsphere_admin -d catalog_db   -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d pricing_db   -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d inventory_db -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d order_db     -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d payment_db   -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d shipping_db  -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d bulk_import_db -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
psql -h localhost -p 5432 -U shopsphere_admin -d batch_db     -c "SELECT * FROM _shopsphere_healthcheck ORDER BY checked_at DESC;"
```

Expect exactly one row (`id = 1`, a recent `checked_at`) printed for each of the eight
databases. If a database is missing or the role can't connect, this is where you'll see
it — a `FATAL: database "..." does not exist` or `password authentication failed` here
means step 1 didn't complete, not a problem with step 2.

### 2c. Catalog-level verification (confirms role + databases exist, independent of the table above)

```sql
-- Run as any user, connected to any database — these read system catalogs, not app data.
SELECT rolname, rolcreatedb, rolcanlogin FROM pg_roles WHERE rolname = 'shopsphere_admin';
SELECT datname, pg_get_userbyid(datdba) AS owner FROM pg_database WHERE datname LIKE '%\_db' ESCAPE '\';
```

```bash
psql -h localhost -p 5432 -U shopsphere_admin -d catalog_db -c "\du shopsphere_admin"
psql -h localhost -p 5432 -U shopsphere_admin -d catalog_db -c "\l"
```

`\du shopsphere_admin` should show the role with login + createdb privileges; `\l`
should list all eight `*_db` databases owned by `shopsphere_admin`.

---

## 3. Cleanup (DDL — only if you need to start over)

```sql
DROP DATABASE IF EXISTS catalog_db;
DROP DATABASE IF EXISTS pricing_db;
DROP DATABASE IF EXISTS inventory_db;
DROP DATABASE IF EXISTS order_db;
DROP DATABASE IF EXISTS payment_db;
DROP DATABASE IF EXISTS shipping_db;
DROP DATABASE IF EXISTS bulk_import_db;
DROP DATABASE IF EXISTS batch_db;
DROP ROLE IF EXISTS shopsphere_admin;
```

Run as the native superuser, same connection as step 1. Unlike the Dockerized instance
(where `docker compose down -v` wipes everything in one command), the native install
has no equivalent — this script is that equivalent for a clean re-run.
