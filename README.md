# EventHub

Event and ticket platform. Backend: Spring Boot 3 + PostgreSQL (`backend/`). Frontend: coming later (`frontend/`).

## Run (dev)

```bash
cp .env.example .env        # then edit values
docker compose up -d        # PostgreSQL 16 on localhost:5432
cd backend
./mvnw spring-boot:run
```

Health check: `curl localhost:8080/actuator/health`

The app reads env vars; defaults in `application.yml` match the dev `.env`. For custom values export them first: `set -a; source ../.env; set +a`.

## Environment variables

| Variable | Description | Dev default |
|---|---|---|
| `DB_URL` | JDBC URL | `jdbc:postgresql://localhost:5432/eventhub` |
| `DB_USER` | DB user | `eventhub` |
| `DB_PASSWORD` | DB password | `eventhub` |
| `JWT_SECRET` | JWT signing key (>= 32 bytes) | dev placeholder |
| `JWT_EXPIRATION_MS` | Token lifetime in ms | `86400000` |
| `ADMIN_EMAIL` | Bootstrap admin email (created at startup if absent; skip if empty) | empty |
| `ADMIN_PASSWORD` | Bootstrap admin password | empty |
| `UPLOAD_DIR` | Upload directory | `./uploads` |
