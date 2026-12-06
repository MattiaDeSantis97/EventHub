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

All endpoints need `Authorization: Bearer <token>` except `/api/auth/**` and the public catalog reads (`GET` on `/api/categories`, `/api/venues`, `/api/venues/{id}`, `/api/events`, `/api/events/{id}`, `/api/events/{id}/reviews`, `/api/events/trending`, `/api/stats/**`). Errors always use the same JSON shape (`timestamp`, `status`, `error`, `message`, `path`, `details`).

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
| GET | `/api/events` | Public: only `PUBLISHED`, paginated, default sort `startAt` asc (`?page=0&size=20&sort=startAt,asc`). Optional filters (combined with AND): `q` (title or description contains, case-insensitive), `city` (venue city), `categoryId`, `type` (`CONCERT`/`CONFERENCE`), `minPrice`, `maxPrice` (on `basePrice`), `from`, `to` (ISO instants on `startAt`), `organizerId`, `onlyAvailable=true` (at least one ticket type not sold out). `sort` only on `startAt`, `basePrice`, `title`, `createdAt` (`,asc`/`,desc`), anything else 400 |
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
| POST | `/api/orders` | Any logged-in user. Body `{items: [{ticketTypeId, quantity (1..10)}], holderName?}` (max 20 items). One transaction: 201 with the order (`PAID`, payment is simulated) and one ticket per unit (random UUID `code`). 409 if the event is not `PUBLISHED` or already started, 409 "Sold out", 400 if the items use different currencies, 404 if a ticket type is missing |
| GET | `/api/orders/mine` | Own orders, paginated, newest first |
| GET | `/api/orders/{id}` | Buyer or ADMIN, otherwise 404 |
| POST | `/api/orders/{id}/cancel` | Buyer or ADMIN (else 404). Only `PAID` and only if every event starts more than 24h from now (else 409). Tickets go back on sale, status `CANCELLED` |
| GET | `/api/tickets/mine` | Own tickets (all orders, with `orderStatus`), with event title and start, paginated |
| GET | `/api/events/{eventId}/orders` | ORGANIZER of the event or ADMIN (else 403): orders with tickets of the event, paginated |
| GET | `/api/events/{eventId}/sales` | ORGANIZER of the event or ADMIN (else 403): `{ticketsSold, revenue, currency}`, only `PAID` orders |
| GET | `/api/events/{eventId}/reviews` | Public, paginated, newest first. Reviewer shown as first name + last initial (`Mario R.`) |
| POST | `/api/events/{eventId}/reviews` | Logged-in user. Body `{rating (1..5), comment? (max 1000)}`. 403 without a ticket in a `PAID` order for the event, 409 if the event has not ended yet, 409 if already reviewed |
| PUT | `/api/reviews/{id}` | Author or ADMIN (else 403). Same body |
| DELETE | `/api/reviews/{id}` | Author or ADMIN (else 403): 204 |
| GET | `/api/users/me/recommendations` | Logged-in user: up to 10 upcoming `PUBLISHED` events in categories where the user has a `PAID` ticket, without the events already bought |
| GET | `/api/events/trending?limit=10` | Public: upcoming `PUBLISHED` events ranked by tickets sold (PAID orders) in the last 30 days, ties by average rating. `limit` 1..50 |
| GET | `/api/stats/categories` | Public: per category, number of `PUBLISHED` events and average `basePrice` (0 if none) |
| GET | `/api/events/{id}/stats` | ORGANIZER of the event or ADMIN (else 403): `ticketsSold`, `revenue`, `ordersCount`, `averageRating`, `reviewCount`, per ticket type `sold`/`total`/`sellThroughPercent`. Only `PAID` orders |
| GET | `/api/organizer/stats` | ORGANIZER/ADMIN: own totals (`eventsCount`, `ticketsSold`, `revenue`) and one row per event, highest revenue first. ADMIN may pass `?organizerId=` (others get 403) |
| GET | `/api/admin/stats/top-organizers?limit=5` | ADMIN: organizers by `PAID` revenue. `limit` 1..50 |
| GET | `/api/admin/stats/sales-by-month?year=YYYY` | ADMIN: 12 rows (`month` `YYYY-MM`, `ticketsSold`, `revenue`), months without sales included with 0. Months in UTC. `year` 2000..2100 |

The event JSON has `type`, the common fields, `venue`, `category`, `organizer` (`id`, `firstName`, `lastName`), `artist`/`genre` or `speakers`/`agenda` (the other pair is `null`), `ticketTypes`, `averageRating` (1 decimal, `null` without reviews) and `reviewCount`.

### Role matrix (catalog)

| Action | Anonymous | USER | ORGANIZER | ADMIN |
|---|---|---|---|---|
| Read categories, venues, published events | yes | yes | yes | yes |
| Create/edit/delete categories | no | no | no | yes |
| Create/edit venues | no | no | yes | yes |
| Delete venues | no | no | no | yes |
| Create events, list own (`/mine`) | no | no | yes | yes |
| See DRAFT/CANCELLED, edit, publish, cancel, delete an event, manage its ticket types | no | no | own events only | any event |

### Role matrix (orders and reviews)

| Action | Anonymous | USER | ORGANIZER | ADMIN |
|---|---|---|---|---|
| Buy tickets, list own orders and tickets | no | yes | yes | yes |
| Read or cancel an order | no | own only | own only | any |
| Orders and sales summary of an event | no | no | own events only | any event |
| Read reviews | yes | yes | yes | yes |
| Write a review (ticket in a PAID order, event ended) | no | yes | yes | yes |
| Edit/delete a review | no | own only | own only | any |

### Query techniques

Revenue always means the sum of `tickets.price` of `PAID` orders (cancelled orders never count). Aggregates return 0, not null.

| Technique | Endpoint | File |
|---|---|---|
| Spring Data Specification (JPA Criteria) | `GET /api/events` (filters) | `backend/src/main/java/it/eventhub/event/EventSpecs.java` |
| Sort whitelist | `GET /api/events`, `GET /api/events/mine` | `EventService.requireSortable` |
| JPQL + interface projection | `/api/events/{id}/stats`, `/api/organizer/stats`, `/api/admin/stats/top-organizers` | `backend/src/main/java/it/eventhub/stats/StatsRepository.java` |
| JPQL + DTO constructor projection (`select new`) | `/api/stats/categories` | `StatsRepository.categoryStats`, `CategoryStatsDto.java` |
| JPQL with subqueries | `/api/users/me/recommendations` | `backend/src/main/java/it/eventhub/domain/EventRepository.java` (`recommendedFor`) |
| Native SQL (`nativeQuery = true`: CTE, `date_trunc`, `generate_series`) | `/api/admin/stats/sales-by-month`, `/api/events/trending` | `StatsRepository.salesByMonth`, `StatsRepository.trending` |
| Indexes | used by the queries above | `backend/src/main/resources/db/migration/V4__indexes.sql` |

The user JSON has `profileImageUrl` (e.g. `/api/users/5/image`) or `null`; the file path on disk is never exposed.
