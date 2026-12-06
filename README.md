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

All endpoints need `Authorization: Bearer <token>` except `/api/auth/**` and the public catalog reads (`GET` on `/api/categories`, `/api/venues`, `/api/venues/{id}`, `/api/events`, `/api/events/{id}`). Errors always use the same JSON shape (`timestamp`, `status`, `error`, `message`, `path`, `details`).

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
| GET | `/api/categories` | Public: all categories, by name |
| POST | `/api/categories` | ADMIN: body `{name, description}`. 409 if the name exists |
| PUT | `/api/categories/{id}` | ADMIN: update |
| DELETE | `/api/categories/{id}` | ADMIN: 204, 409 if events use it |
| GET | `/api/venues` | Public: paginated, sorted by name |
| GET | `/api/venues/{id}` | Public |
| POST | `/api/venues` | ORGANIZER/ADMIN: `{name, address, city, country, latitude (-90..90), longitude (-180..180), capacity (>0)}` |
| PUT | `/api/venues/{id}` | ORGANIZER/ADMIN: update |
| DELETE | `/api/venues/{id}` | ADMIN: 204, 409 if events use it |
| GET | `/api/events` | Public: only `PUBLISHED`, paginated, default sort `startAt` asc (`?page=0&size=20&sort=startAt,asc`) |
| GET | `/api/events/{id}` | Public if `PUBLISHED`; `DRAFT`/`CANCELLED` only for the owner or ADMIN, otherwise 404 |
| GET | `/api/events/mine` | ORGANIZER/ADMIN: own events, all statuses, paginated |
| POST | `/api/events` | ORGANIZER/ADMIN: create as `DRAFT`. Body: `type` (`CONCERT` or `CONFERENCE`), `title`, `description`, `startAt` (future), `endAt` (> startAt), `basePrice` (>= 0), `currency` (default `EUR`), `venueId`, `categoryId`; concert: `artist` (required), `genre`; conference: `speakers`, `agenda`. 404 if venue/category missing |
| PUT | `/api/events/{id}` | Owner or ADMIN (else 403). Same body; `type` cannot change (400) |
| POST | `/api/events/{id}/publish` | Owner or ADMIN: `DRAFT` -> `PUBLISHED`, else 409 |
| POST | `/api/events/{id}/cancel` | Owner or ADMIN: `PUBLISHED` -> `CANCELLED`, else 409 |
| DELETE | `/api/events/{id}` | Owner or ADMIN: 204, only `DRAFT` (else 409) |
| POST | `/api/events/{eventId}/ticket-types` | Owner or ADMIN: `{name, price (>= 0), quantityTotal (>= 1)}`. 409 if the name exists in the event |
| PUT | `/api/ticket-types/{id}` | Owner or ADMIN: 409 if `quantityTotal` < `quantitySold` |
| DELETE | `/api/ticket-types/{id}` | Owner or ADMIN: 204, 409 if tickets were sold |

The event JSON has `type`, the common fields, `venue`, `category`, `organizer` (`id`, `firstName`, `lastName`), `artist`/`genre` or `speakers`/`agenda` (the other pair is `null`) and `ticketTypes`.

### Role matrix (catalog)

| Action | Anonymous | USER | ORGANIZER | ADMIN |
|---|---|---|---|---|
| Read categories, venues, published events | yes | yes | yes | yes |
| Create/edit/delete categories | no | no | no | yes |
| Create/edit venues | no | no | yes | yes |
| Delete venues | no | no | no | yes |
| Create events, list own (`/mine`) | no | no | yes | yes |
| See DRAFT/CANCELLED, edit, publish, cancel, delete an event, manage its ticket types | no | no | own events only | any event |

The user JSON has `profileImageUrl` (e.g. `/api/users/5/image`) or `null`; the file path on disk is never exposed.
