# EventHub

Event and ticket platform. Backend: Spring Boot 3 + PostgreSQL (`backend/`). Frontend: coming later (`frontend/`).

## Running

Prerequisites: Docker Desktop (running), Java 21 (only for modes 1 and 3; mode 2 builds inside Docker). First time: `cp .env.example .env` and set at least `DB_PASSWORD` and `JWT_SECRET` (`openssl rand -base64 48`).

### Mode 1: app from the IDE / Maven, database in Docker (daily development)

```bash
docker compose up -d        # only PostgreSQL 16 on localhost:5432 (the app service has a profile, so it is not started)
cd backend
set -a; source ../.env; set +a
./mvnw spring-boot:run      # or run EventhubApplication from the IDE with the same env vars
```

Health check: `curl localhost:8080/actuator/health`. Defaults in `application.yml` match the dev `.env` except `JWT_SECRET`, which has no default.

### Mode 2: everything in Docker (database + app)

```bash
docker compose --profile full up -d --build   # builds backend/Dockerfile, starts db, then app when db is healthy
docker compose --profile full ps              # app becomes "healthy" after ~20-40 s
curl localhost:8080/actuator/health
docker compose --profile full down            # stops both (data volumes are kept; add -v to delete them)
```

Compose reads `.env` and passes the values to the app, but overrides `DB_URL` to `jdbc:postgresql://db:5432/eventhub` (inside the compose network the database host is the service name `db`) and `UPLOAD_DIR` to `/app/uploads` (named volume `uploads`). The image runs as a non-root user and has a healthcheck on `/actuator/health`. The image build does not run the tests (they need Docker); run them with mode 3.

### Mode 3: tests (Testcontainers)

```bash
cd backend
./mvnw verify
```

Tests do not use the dev database: they start their own throwaway `postgres:16` container (one for the whole run, through the `jdbc:tc:` URL in `src/test/resources/config/application.yml`), Flyway builds the schema from V1, and the container is removed at the end. Docker must be running; the compose `db` can be up or down. `MigrationsTest` checks that all migrations apply on a clean database.

### Troubleshooting

- **Docker not running**: `docker compose` says it cannot connect to the daemon; tests fail with `Could not find a valid Docker environment`. Start Docker Desktop and wait until it is ready.
- **Port 5432 busy** (a local PostgreSQL): `lsof -i :5432`, stop that server, or change the left side of `"5432:5432"` in `docker-compose.yml` and `DB_URL` accordingly. Tests are not affected (the test container uses a random port).
- **Port 8080 busy** (mode 1 app still running while starting mode 2, or the opposite): `lsof -i :8080` and stop the other one.
- **Testcontainers socket on macOS**: recent Testcontainers versions find Docker Desktop's socket (`~/.docker/run/docker.sock`) by themselves. If yours does not, either enable "Allow the default Docker socket to be used" in Docker Desktop (Settings > Advanced) or create `~/.testcontainers.properties` (user-specific, not in the repo) with `docker.host=unix:///Users/<you>/.docker/run/docker.sock`.
- **`set JWT_SECRET in .env`**: compose refuses to start without `JWT_SECRET` in `.env`, on purpose. Compose checks the whole file, so this applies to `docker compose up -d` (db only) too.

## Postman

All endpoints (REST, GraphQL, external-API endpoints) are in [`postman/`](postman/): collection `postman/EventHub.postman_collection.json`, environment `postman/EventHub.postman_environment.json`. Set `adminEmail`/`adminPassword` to the `ADMIN_EMAIL`/`ADMIN_PASSWORD` values in your `.env`, then run the folders in order (00 Setup first). Command line:

```bash
cd postman && set -a && source ../.env && set +a
npx newman run EventHub.postman_collection.json -e EventHub.postman_environment.json \
  --env-var adminEmail="$ADMIN_EMAIL" --env-var adminPassword="$ADMIN_PASSWORD"
```

Details (run order, variables, review happy path): [`postman/README.md`](postman/README.md).

## Environment variables

| Variable | Description | Dev default |
|---|---|---|
| `DB_URL` | JDBC URL | `jdbc:postgresql://localhost:5432/eventhub` |
| `DB_USER` | DB user | `eventhub` |
| `DB_PASSWORD` | DB password | `eventhub` |
| `JWT_SECRET` | JWT signing key (>= 32 bytes). Required: the app does not start without it. Generate one with `openssl rand -base64 48` | none |
| `JWT_EXPIRATION_MS` | Token lifetime in ms | `86400000` |
| `ADMIN_EMAIL` | Bootstrap admin email (created at startup if absent; skip if empty) | empty |
| `ADMIN_PASSWORD` | Bootstrap admin password | empty |
| `UPLOAD_DIR` | Upload directory (profile images go in `profile-images/` inside it; relative paths are resolved from the folder where the app starts, e.g. `backend/`). Not versioned (`uploads/` is in `.gitignore`) | `./uploads` |
| `GRAPHIQL_ENABLED` | GraphiQL page at `/graphiql` (set `false` in production) | `true` |
| `GRAPHQL_INTROSPECTION` | GraphQL schema introspection, needed by GraphiQL (set `false` in production) | `true` |

All variables are read from `.env` in both run modes. In mode 2 compose overrides `DB_URL` (host `db`) and `UPLOAD_DIR` (`/app/uploads`). `DB_USER`/`DB_PASSWORD` are also used by the `db` container to create the database user. Tests ignore all of these: they use their own container and the test values in `src/test/resources/config/application.yml`.

## Features

- Registration and login with JWT (BCrypt passwords), roles `USER`, `ORGANIZER`, `ADMIN`
- Admin: list users, change roles
- Profile: edit personal data, change password
- Profile image: JPEG, PNG or WEBP, max 2MB, checked by file content (magic bytes), stored with a server-generated name

## Endpoints

All endpoints need `Authorization: Bearer <token>` except `/api/auth/**` and the public catalog reads (`GET` on `/api/categories`, `/api/venues`, `/api/venues/{id}`, `/api/events`, `/api/events/{id}`, `/api/events/{id}/reviews`, `/api/events/{id}/weather`, `/api/events/trending`, `/api/stats/**`). Errors always use the same JSON shape (`timestamp`, `status`, `error`, `message`, `path`, `details`).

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
| POST | `/api/venues` | ORGANIZER/ADMIN: `{name, address, city, country, latitude (-90..90), longitude (-180..180), capacity (>0)}`. `latitude`/`longitude` both or none: if missing they are looked up from the address (Nominatim); if the lookup fails the venue is saved without coordinates |
| PUT | `/api/venues/{id}` | ORGANIZER/ADMIN: update. Without coordinates in the body: geocoded again only if address/city/country changed, otherwise the old coordinates are kept |
| POST | `/api/venues/{id}/geocode` | ORGANIZER/ADMIN: geocode the address again and store the coordinates. 422 if no place is found, 503 if Nominatim is down |
| DELETE | `/api/venues/{id}` | ADMIN: 204, 409 if events use it |
| GET | `/api/events` | Public: only `PUBLISHED`, paginated, default sort `startAt` asc (`?page=0&size=20&sort=startAt,asc`). Optional filters (combined with AND): `q` (title or description contains, case-insensitive), `city` (venue city), `categoryId`, `type` (`CONCERT`/`CONFERENCE`), `minPrice`, `maxPrice` (on `basePrice`), `from`, `to` (ISO instants on `startAt`), `organizerId`, `onlyAvailable=true` (at least one ticket type not sold out). `sort` only on `startAt`, `basePrice`, `title`, `createdAt` (`,asc`/`,desc`), anything else 400. Optional `currency` (e.g. `USD`): adds `convertedPrice` (see External APIs) |
| GET | `/api/events/{id}` | Public if `PUBLISHED`; `DRAFT`/`CANCELLED` only for the owner or ADMIN, otherwise 404. Optional `currency` as in the list |
| GET | `/api/events/{id}/weather` | Same visibility as the detail. Forecast for the event day at the venue (Open-Meteo): `{available, date, tempMax, tempMin, precipitationProbability, weatherDescription, outdoorRisk, source}` or `{available: false, reason}`. 503 if Open-Meteo is down |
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

The event JSON has `type`, the common fields, `venue`, `category`, `organizer` (`id`, `firstName`, `lastName`), `artist`/`genre` or `speakers`/`agenda` (the other pair is `null`), `ticketTypes`, `averageRating` (1 decimal, `null` without reviews), `reviewCount` and `convertedPrice` (`null` unless `?currency=` is used; same field on each ticket type).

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

## External APIs

Three free public APIs, no API keys. Code in `backend/src/main/java/it/eventhub/external/` (one client class per API, Spring `RestClient`). Every call has a connect timeout of 2s and a read timeout of 4s (`ExternalApiConfig`).

| API | Used for | Endpoints | When it fails |
|---|---|---|---|
| [Nominatim](https://nominatim.org/release-docs/latest/api/Search/) (OpenStreetMap) | Address -> `latitude`/`longitude` of a venue | `POST /api/venues`, `PUT /api/venues/{id}` (automatic, only when the body has no coordinates), `POST /api/venues/{id}/geocode` (on demand) | Create/update: venue saved without coordinates (warning in the log). `/geocode`: 503 (422 if the address is not found) |
| [Open-Meteo](https://open-meteo.com/en/docs) | Weather forecast for the event day at the venue; `outdoorRisk: true` when the rain probability is >= 60% | `GET /api/events/{id}/weather` | 503. Not an error: venue without coordinates or date outside the forecast window (today + 15 days) -> 200 `{available: false, reason}` |
| [Frankfurter](https://frankfurter.dev/) (ECB rates) | Price conversion: `?currency=USD` adds `convertedPrice {amount, currency, rate, rateDate}` to the event and to each ticket type | `GET /api/events`, `GET /api/events/{id}` | Events returned anyway, `convertedPrice: null` (warning in the log). Same currency as the event: no call (rate 1). Bad format (`usd`, `DOLLAR`) or currency unknown to Frankfurter: 400 |

Caches (in memory, per app instance): forecasts 30 minutes per (latitude, longitude, date), exchange rates 1 hour per currency pair. Errors are never cached.

Rate limit: Nominatim allows max 1 request per second and asks for an identifying `User-Agent`. The app calls it only when a venue is written, waits so that two calls are at least 1s apart (`app.external.nominatim.min-interval`) and sends `app.external.user-agent` (default `EventHubUniversityProject/1.0`, no personal data).

| Property (`application.yml`) | Env var | Default |
|---|---|---|
| `app.external.user-agent` | `EXTERNAL_USER_AGENT` | `EventHubUniversityProject/1.0` |
| `app.external.connect-timeout` / `read-timeout` | - | `2s` / `4s` |
| `app.external.nominatim.base-url` | `NOMINATIM_URL` | `https://nominatim.openstreetmap.org` |
| `app.external.nominatim.min-interval` | - | `1s` |
| `app.external.open-meteo.base-url` | `OPEN_METEO_URL` | `https://api.open-meteo.com` |
| `app.external.open-meteo.forecast-days` | - | `16` |
| `app.external.frankfurter.base-url` | `FRANKFURTER_URL` | `https://api.frankfurter.dev` |

Tests never use the network: `backend/src/test/resources/config/application.yml` points the three URLs to a closed local port, and `ExternalApisFlowTest` starts a small fake HTTP server (JDK `HttpServer`) on localhost.

## GraphQL

Optional extra, next to the REST API (which stays the main one). Code in `backend/src/main/java/it/eventhub/graphql/`, schema in `backend/src/main/resources/graphql/schema.graphqls`. The resolvers only call the existing services (`EventService`, `ReviewService`, `OrderService`, `StatsService`): same search, same rules, same queries as REST.

- Endpoint: `POST /graphql` with body `{"query": "...", "variables": {...}}`. GraphQL always answers HTTP 200; failures are in `errors[]`.
- GraphiQL (browser playground): `http://localhost:8080/graphiql`. To call protected fields open the **Headers** tab and paste `{"Authorization": "Bearer <token from /api/auth/login>"}`.

### Schema overview

| Operation | Access | Notes |
|---|---|---|
| `events(filter, page, size, sortBy, direction): EventPage!` | public | PUBLISHED only; filter `q`, `city`, `categoryId`, `type`, `minPrice`, `maxPrice`, `onlyAvailable`; `sortBy` `START_AT`/`BASE_PRICE`/`TITLE`; `size` capped at 50 |
| `event(id): Event` | public | DRAFT/CANCELLED only for owner or ADMIN, otherwise `null` + `NOT_FOUND` error |
| `categoryStats: [CategoryStat!]!` | public | same numbers as `GET /api/stats/categories` |
| `myOrders(page, size): OrderPage!` | logged in | only the caller's orders |
| `organizerStats: OrganizerStats` | ORGANIZER, ADMIN | the caller's sales |
| `createReview(eventId, rating, comment): Review!` (mutation) | logged in | same rules as `POST /api/events/{id}/reviews` |

`Event` is an interface implemented by `Concert` (`artist`, `genre`) and `Conference` (`speakers`, `agenda`), like the JOINED inheritance in the DB; read the specific fields with inline fragments (`... on Concert { artist }`). `ticketTypes`, `reviews`, `averageRating`, `reviewCount` are loaded only when asked, with one query for all the events of the response (`@BatchMapping`, no N+1). Reviewers are shown as "Mario R."; users only expose `id`, `firstName`, `lastName` (no email, no password hash).

Security: `/graphql` and `/graphiql` are open at HTTP level, the JWT filter still reads the token, and each protected field has `@PreAuthorize`. Errors have `extensions.classification`: `UNAUTHORIZED` (no/invalid token), `FORBIDDEN` (wrong role or rule), `NOT_FOUND`, `BAD_REQUEST` (validation), `CONFLICT`, `INTERNAL_ERROR` (generic message, details only in the server log).

Protections: max query depth 15 (`GraphQlConfig.MAX_DEPTH`; GraphiQL's own schema query needs about 13), page size max 50.

Production: turn off GraphiQL and introspection (the schema description) with `GRAPHIQL_ENABLED=false` and `GRAPHQL_INTROSPECTION=false`.

### Examples

Search with filter, paging and sort (public):

```graphql
{
  events(filter: {city: "Verona", maxPrice: 50}, page: 0, size: 5, sortBy: BASE_PRICE, direction: ASC) {
    totalElements totalPages
    content {
      __typename id title startAt basePrice
      venue { name city }
      ... on Concert { artist genre }
      ... on Conference { speakers }
    }
  }
}
```

One event with nested data (public):

```graphql
{
  event(id: 1) {
    title type averageRating reviewCount
    organizer { firstName lastName }
    ticketTypes { name price quantityTotal quantitySold }
    reviews { rating comment reviewer createdAt }
  }
}
```

My orders (header `Authorization: Bearer <token>`):

```graphql
{
  myOrders(page: 0, size: 10) {
    totalElements
    content { id status total currency createdAt tickets { code eventTitle ticketTypeName } }
  }
}
```

Write a review (header `Authorization: Bearer <token>`):

```graphql
mutation {
  createReview(eventId: 1, rating: 5, comment: "Great show") { id rating comment reviewer }
}
```

Same call with curl:

```bash
curl -s localhost:8080/graphql -H 'Content-Type: application/json' \
  -d '{"query":"{ categoryStats { name publishedEvents averageBasePrice } }"}'
```
