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
| `UPLOAD_DIR` | Upload directory (profile images go in `profile-images/` inside it; relative paths are resolved from the folder where the app starts, e.g. `backend/`). Not versioned (`uploads/` is in `.gitignore`) | `./uploads` |

## Features

- Registration and login with JWT (BCrypt passwords), roles `USER`, `ORGANIZER`, `ADMIN`
- Admin: list users, change roles
- Profile: edit personal data, change password
- Profile image: JPEG, PNG or WEBP, max 2MB, checked by file content (magic bytes), stored with a server-generated name

## Endpoints

All endpoints except `/api/auth/**` need `Authorization: Bearer <token>`. Errors always use the same JSON shape (`timestamp`, `status`, `error`, `message`, `path`, `details`).

| Method | Path | Description |
|---|---|---|
| POST | `/api/auth/register` | Register (201, returns user) |
| POST | `/api/auth/login` | Login, returns `accessToken` |
| GET | `/api/users/me` | Current user |
| PUT | `/api/users/me` | Update `firstName`, `lastName`, `phone`, `birthDate`, `city`, `bio` (full replace: missing optional fields become null). Email and password are not changed here |
| PUT | `/api/users/me/password` | Body `{currentPassword, newPassword}`. 204 on success, 400 if the current password is wrong or the new one breaks the rules |
| POST | `/api/users/me/image` | Multipart, field `file`. 415 if not JPEG/PNG/WEBP, 413 if over 2MB. Replaces (and deletes) the previous image |
| DELETE | `/api/users/me/image` | Remove the profile image |
| GET | `/api/users/{id}/image` | Image bytes with the right `Content-Type`, 404 if none (any logged-in user) |
| GET | `/api/admin/users` | ADMIN: paginated user list |
| PUT | `/api/admin/users/{id}/roles` | ADMIN: set roles |

The user JSON has `profileImageUrl` (e.g. `/api/users/5/image`) or `null`; the file path on disk is never exposed.
