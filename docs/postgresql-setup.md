# PostgreSQL Setup Guide

The ChatNow server uses **PostgreSQL** as its persistent database via [HikariCP](https://github.com/brettwooldridge/HikariCP) connection pool with [Flyway](https://flywaydb.org/) migrations.

---

## Prerequisites

### Option A: Docker (recommended for local dev)

```bash
docker compose up -d
```

This starts a PostgreSQL 16 container on port 5432 with the default `chatnow` / `chatnow_dev` credentials.

### Option B: Native PostgreSQL

Install PostgreSQL on your machine:

**macOS (Homebrew):**

```bash
brew install postgresql@16
brew services start postgresql@16
```

**Linux (Debian/Ubuntu):**

```bash
sudo apt install postgresql
sudo systemctl start postgresql
```

**Windows:** Download from [postgresql.org/download](https://www.postgresql.org/download/).

### Creating the Database

Open a `psql` shell:

```bash
psql -U postgres
```

Then:

```sql
CREATE USER chatnow WITH PASSWORD 'chatnow_dev';
CREATE DATABASE chatnow OWNER chatnow;
GRANT ALL PRIVILEGES ON DATABASE chatnow TO chatnow;
\c chatnow
GRANT ALL ON SCHEMA public TO chatnow;
\q
```

---

## Configuration

The server resolves database connection settings in this order:

1. **Environment variables** (preferred for production / CI):

   | Variable | Default | Description |
   |----------|---------|-------------|
   | `DATABASE_URL` | built from components | Full JDBC URL (e.g. `jdbc:postgresql://localhost:5432/chatnow`) |
   | `DATABASE_HOST` | `localhost` | PostgreSQL host |
   | `DATABASE_PORT` | `5432` | PostgreSQL port |
   | `DATABASE_NAME` | `chatnow` | Database name |
   | `DATABASE_USER` | `chatnow` | Database user |
   | `DATABASE_PASSWORD` | `chatnow_dev` | Database password |

2. **Password file** (`server/.pg_password`) — same pattern as `.jwt_secret`:

   ```bash
   echo -n 'your_password_here' > server/.pg_password
   ```

3. **Default fallback** — for local development: `localhost:5432/chatnow` with `chatnow` / `chatnow_dev`.

### .env.example

A reference file at [`.env.example`](../.env.example) documents all available environment variables. Copy it to use as a starting point:

```bash
cp .env.example .env
```

The server reads from environment variables directly — you can source a `.env` file or use your shell's native env-var mechanism.

### Verifying the connection

```bash
psql -h localhost -U chatnow -d chatnow -c "SELECT 1;"
```

---

## How It Works

### Schema Migrations (Flyway)

Database schema is managed by **Flyway** — versioned migration files in `server/src/main/resources/db/migration/`:

| Migration | Description |
|-----------|-------------|
| `V1__initial_schema.sql` | Creates `users`, `otps`, and `pending_telegram_links` tables |
| `V2__add_indexes.sql` | Adds indexes on `otps.expires_at` and `users.telegram_chat_id` |

Migrations run automatically on every server startup via `DatabaseManager.init()`. Flyway tracks applied migrations in a `flyway_schema_history` table and only applies new ones.

To add a new migration, create `V3__description.sql` in the migrations directory and restart the server.

### Database Schema

| Table | Purpose |
|-------|---------|
| `users` | Registered users — phone number (PK), TOTP secret, Telegram chat ID |
| `otps` | Bootstrap OTPs — one-time codes sent via Telegram during auth |
| `pending_telegram_links` | Phone-to-chat mappings from users who DM'd the bot before registering |

### Indexes

- `idx_otps_expires_at` on `otps.expires_at` — speeds up expiry-based cleanup queries
- `idx_users_telegram_chat_id` on `users.telegram_chat_id` — speeds up Telegram chat lookups

### Connection Pool

[HikariCP](https://github.com/brettwooldridge/HikariCP) manages a connection pool:

| Setting | Value | Description |
|---------|-------|-------------|
| Maximum pool size | 10 | Max concurrent connections |
| Minimum idle | 2 | Connections kept alive in the pool |
| Connection timeout | 10s | How long to wait for a connection |
| Idle timeout | 30s | How long to keep idle connections |
| Max lifetime | 10min | Max connection lifetime |

Pool statistics (active, idle, total, waiting connections) are exposed via the health endpoint.

### Scheduled Cleanup

A background coroutine runs every **5 minutes** and removes:

- **Expired OTPs** — entries past their `expires_at` timestamp
- **Stale pending Telegram links** — entries older than 24 hours

This prevents the `otps` and `pending_telegram_links` tables from accumulating stale data.

### Health Endpoint

`GET /health` — returns database connectivity status and connection pool metrics:

```json
{
  "status": "ok",
  "database": true,
  "pool": {
    "active": 0,
    "idle": 2,
    "total": 2,
    "waiting": 0
  }
}
```

Returns HTTP 200 when the database is reachable, 503 when degraded.

---

## Running the Server

```bash
# With Docker
docker compose up -d

# Start the server
./gradlew :server:run
```

The first startup creates the tables automatically via Flyway.

---

## Testing

Tests use an **H2 in-memory database** in PostgreSQL-compatibility mode (`MODE=PostgreSQL`), so no PostgreSQL installation is needed to run tests:

```bash
./gradlew :server:test
```

H2 is also managed by Flyway — migrations run against H2 just as they do against PostgreSQL.

---

## Managing Migrations

```bash
# Manually repair or baseline Flyway (if needed)
./gradlew :server:flywayRepair
./gradlew :server:flywayBaseline
```

> The Flyway Gradle plugin is not configured by default. These commands are available if you add the plugin, or you can run Flyway commands programmatically by calling `DatabaseManager.init()`.

---

## Troubleshooting

| Error | Likely Cause | Fix |
|-------|-------------|-----|
| `Connection refused` | PostgreSQL not running | `docker compose up -d` or check native install |
| `FATAL: database "chatnow" does not exist` | Database not created | Run `CREATE DATABASE chatnow OWNER chatnow;` in `psql` |
| `FATAL: password authentication failed` | Wrong password | Check `DATABASE_PASSWORD` env var or `.pg_password` file |
| `FlywayMigrationException` | Schema mismatch | Check `flyway_schema_history` table; run `DROP SCHEMA public CASCADE; CREATE SCHEMA public;` and restart |
| `org.h2.jdbc.JdbcSQLSyntaxErrorException` in tests | H2 compatibility mode | Ensure `MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE` is in the JDBC URL |

### Reset Database Completely

```bash
# With Docker
docker compose down -v && docker compose up -d

# Native
psql -U postgres -c "DROP DATABASE chatnow;"
psql -U postgres -c "CREATE DATABASE chatnow OWNER chatnow;"
```
