# EventHub

EventHub is the backend of an event and ticketing platform, written in Spring Boot with a PostgreSQL database. Users browse published events (concerts and conferences), buy tickets and review the events they attended. Organizers create venues and events, define ticket types and look at their sales. Admins manage users, roles and categories and can see platform-wide statistics. The project exposes a REST API (the main one) plus a small GraphQL API, and it calls three free public APIs for geocoding, weather and currency conversion.

The backend is the graded part. A small demo front end lives in `frontend/` (see "Frontend (demo)" below); everything is also covered by the automated test suite and the Postman collection in `postman/`.

## Tech stack

| Part | Version / library |
|---|---|
| Language | Java 21 |
| Framework | Spring Boot 3.5.16 (Web, Data JPA, Validation, Security, Actuator, GraphQL) |
| Database | PostgreSQL 16, schema managed by Flyway (`V1` to `V4`), Hibernate in `validate` mode |
| Auth | JWT with jjwt 0.12.7 (HS256), BCrypt password hashes |
| HTTP clients | Spring `RestClient` (Nominatim, Open-Meteo, Frankfurter) |
| Build | Maven wrapper (`backend/mvnw`), Lombok |
| Tests | JUnit 5, Spring Boot Test, Spring Security Test, Spring GraphQL Test, Testcontainers (PostgreSQL) |
| Runtime | Docker Compose, multi-stage `backend/Dockerfile` (Temurin 21 JRE, non-root user) |

## Exam requirements checklist

| Requirement | Where it is satisfied |
|---|---|
| At least 8 tables | 12 tables: `roles`, `users`, `user_roles`, `venues`, `categories`, `events`, `concerts`, `conferences`, `ticket_types`, `orders`, `tickets`, `reviews` (`backend/src/main/resources/db/migration/V2__domain.sql`) |
| Inheritance | `Event` (abstract, `@Inheritance(strategy = JOINED)`, discriminator `dtype`) with subclasses `Concert` and `Conference`, each in its own table joined on `event_id` (`backend/src/main/java/it/eventhub/domain/`) |
| User management | Registration with email, password, first/last name, phone, birth date, city, bio; profile update, password change, profile image upload (`auth/UserController.java`, `auth/ProfileImageService.java`) |
| Consistent REST API | Resource URLs under `/api`, standard verbs and status codes (201 create, 204 delete, 404, 409 conflicts), pagination with `page`/`size`/`sort`, one error JSON shape everywhere |
| Authentication and roles | Stateless JWT, three roles `USER`, `ORGANIZER`, `ADMIN`, URL rules in `security/SecurityConfig.java` plus `@PreAuthorize` and ownership checks in the services |
| Queries: filtering, sorting, aggregation | Spring Data Specification for the event search, JPQL with projections and subqueries, native SQL with CTE and `generate_series` (see [Query techniques](#query-techniques)) |
| Validation and error handling | Bean Validation on every request DTO, `common/GlobalExceptionHandler.java` maps exceptions to `ApiError` |
| Third-party API | Three: Nominatim (geocoding), Open-Meteo (weather), Frankfurter (exchange rates) |
| GitHub repository and README | This file |
| Postman collection | `postman/EventHub.postman_collection.json`, 166 requests with test scripts |
| Extras | GraphQL API, a third external API, aggregate queries with dedicated indexes (`V4__indexes.sql`), pessimistic locking on ticket purchase, Docker image + Compose, Testcontainers for the tests |

## Quick start

Prerequisites: Docker Desktop (running). Java 21 only for modes 1 and 3; mode 2 builds inside Docker.

First time, from the repository root:

```bash
cp .env.example .env
openssl rand -base64 48        # paste the output as JWT_SECRET in .env
```

In `.env` also set `DB_PASSWORD`, and set `ADMIN_EMAIL` / `ADMIN_PASSWORD` if you want an admin account. At startup the app creates that user with role `ADMIN` when both values are set and the email is not taken yet (`auth/AdminBootstrap.java`). Without it no account can reach the admin endpoints, because registration always gives role `USER`.

### Mode 1: database in Docker, app from Maven or the IDE

```bash
docker compose up -d        # only PostgreSQL 16 on localhost:5432
cd backend
set -a; source ../.env; set +a
./mvnw spring-boot:run      # or run EventhubApplication from the IDE with the same env vars
```

### Mode 2: everything in Docker

```bash
docker compose --profile full up -d --build   # builds backend/Dockerfile, starts db, then app when db is healthy
docker compose --profile full ps              # app becomes "healthy" after about 20-40 s
docker compose --profile full down            # stops both (volumes are kept; add -v to delete them)
```

Compose passes the `.env` values to the app but overrides `DB_URL` to `jdbc:postgresql://db:5432/eventhub` (inside the compose network the database host is `db`) and `UPLOAD_DIR` to `/app/uploads` (named volume `uploads`). The image build skips the tests because they need Docker; run them with mode 3.

### Mode 3: tests

```bash
cd backend
./mvnw verify
```

See [Testing](#testing).

### First requests

```bash
curl localhost:8080/actuator/health

curl -s localhost:8080/api/auth/register -H 'Content-Type: application/json' \
  -d '{"email":"mario@example.com","password":"Passw0rd1","firstName":"Mario","lastName":"Rossi"}'

curl -s localhost:8080/api/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"mario@example.com","password":"Passw0rd1"}'
# -> {"accessToken":"...", ...}

curl -s localhost:8080/api/users/me -H "Authorization: Bearer <accessToken>"
curl -s 'localhost:8080/api/events?city=Verona&sort=basePrice,asc'
```

Passwords need 8 to 72 characters with at least one letter and one digit.

## Environment variables

| Variable | Required | Default | Meaning |
|---|---|---|---|
| `JWT_SECRET` | yes | none | JWT signing key, at least 32 bytes. The app refuses to start without it and compose refuses to start the `app` service. Generate with `openssl rand -base64 48` |
| `DB_URL` | no | `jdbc:postgresql://localhost:5432/eventhub` | JDBC URL (compose sets it to host `db` in mode 2) |
| `DB_USER` | yes for compose | `eventhub` | Database user; the `db` container creates it |
| `DB_PASSWORD` | yes for compose | `eventhub` | Database password; the `db` container uses it too |
| `JWT_EXPIRATION_MS` | no | `86400000` (24 h) | Token lifetime in milliseconds, must be positive |
| `ADMIN_EMAIL` | no | empty | First admin, created at startup if both admin values are set |
| `ADMIN_PASSWORD` | no | empty | Password of the first admin |
| `UPLOAD_DIR` | no | `./uploads` | Where profile images go (`profile-images/` inside it). A relative path starts from the folder the app runs in. Ignored by git |
| `GRAPHIQL_ENABLED` | no | `true` | GraphiQL page at `/graphiql`. Set `false` in production |
| `GRAPHQL_INTROSPECTION` | no | `true` | GraphQL schema introspection, needed by GraphiQL. Set `false` in production |
| `EXTERNAL_USER_AGENT` | no | `EventHubUniversityProject/1.0` | `User-Agent` sent to the external APIs (Nominatim asks for one) |
| `NOMINATIM_URL` | no | `https://nominatim.openstreetmap.org` | Nominatim base URL |
| `OPEN_METEO_URL` | no | `https://api.open-meteo.com` | Open-Meteo base URL |
| `FRANKFURTER_URL` | no | `https://api.frankfurter.dev` | Frankfurter base URL |

The last four are not in `.env.example` and compose does not pass them to the container, so in mode 2 the defaults apply. The tests ignore all of these and use `backend/src/test/resources/config/application.yml`.

## Architecture

### Package layout

```
backend/src/main/java/it/eventhub/
├── EventhubApplication.java
├── auth/        register, login, profile, profile image, admin user management, admin bootstrap
├── category/    categories CRUD
├── venue/       venues CRUD + geocoding
├── event/       events, ticket types, search (EventSpecs), weather
├── order/       orders, tickets, organizer sales
├── review/      reviews
├── stats/       statistics endpoints and their JPQL / native queries
├── graphql/     GraphQL resolvers and config
├── external/    clients for Nominatim, Open-Meteo, Frankfurter + in-memory cache
├── security/    SecurityConfig, JwtService, JwtAuthFilter
├── common/      ApiError, GlobalExceptionHandler
└── domain/      JPA entities and Spring Data repositories
backend/src/main/resources/
├── application.yml
├── db/migration/V1__init.sql ... V4__indexes.sql
└── graphql/schema.graphqls
```

Each feature package has a controller, a service and a `*Dtos.java` file with Java records for requests and responses. Controllers only map HTTP to service calls. Services hold the business rules, the ownership checks and the transactions. Repositories (in `domain/`, plus `stats/StatsRepository.java`) talk to the database. Entities never leave the service layer: the API returns DTOs, so password hashes and file paths are never serialized.

### Security flow

1. `POST /api/auth/login` checks the BCrypt hash and returns a signed JWT (subject = email).
2. On every request `JwtAuthFilter` reads `Authorization: Bearer <token>`, verifies signature and expiry, then loads the user from the database. Roles come from the database, not from the token, so a role change or a disabled account takes effect on the next request.
3. `SecurityConfig` applies the URL rules (public catalog, `/api/admin/**` for ADMIN, `/api/organizer/**` for ORGANIZER/ADMIN, everything else authenticated).
4. `@PreAuthorize` on controller methods checks the role again, and the services check ownership (for example only the organizer of an event, or an ADMIN, can edit it).
5. No session, no CSRF token: the API is stateless.

### Error format

Every error, including 401 and 403 from the security layer, has the same JSON shape (`common/ApiError.java`). `details` appears only for validation errors:

```json
{
  "timestamp": "2026-12-06T10:15:30.123Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "path": "/api/auth/register",
  "details": {
    "password": "must contain at least one letter and one digit"
  }
}
```

Status codes used: 400 validation or malformed body, 401 missing/invalid token, 403 wrong role or not the owner, 404 not found (also used to hide resources the caller may not see), 409 business conflicts and constraint violations, 413/415 bad uploads, 422 address not found by Nominatim, 503 external API down, 500 unexpected errors (generic message, details only in the log).

### ER diagram

```mermaid
erDiagram
    USERS ||--o{ USER_ROLES : has
    ROLES ||--o{ USER_ROLES : "assigned in"
    USERS ||--o{ EVENTS : organizes
    VENUES ||--o{ EVENTS : hosts
    CATEGORIES ||--o{ EVENTS : groups
    EVENTS ||--o| CONCERTS : "is a (JOINED)"
    EVENTS ||--o| CONFERENCES : "is a (JOINED)"
    EVENTS ||--o{ TICKET_TYPES : offers
    USERS ||--o{ ORDERS : places
    ORDERS ||--|{ TICKETS : contains
    TICKET_TYPES ||--o{ TICKETS : "sold as"
    USERS ||--o{ REVIEWS : writes
    EVENTS ||--o{ REVIEWS : receives

    ROLES {
        bigint id PK
        varchar name UK
    }
    USERS {
        bigint id PK
        varchar email UK
        varchar password_hash
        varchar first_name
        varchar last_name
        varchar phone
        date birth_date
        varchar city
        text bio
        varchar profile_image_path
        timestamptz registered_at
        boolean enabled
    }
    USER_ROLES {
        bigint user_id PK, FK
        bigint role_id PK, FK
    }
    VENUES {
        bigint id PK
        varchar name
        varchar address
        varchar city
        varchar country
        double latitude
        double longitude
        int capacity
    }
    CATEGORIES {
        bigint id PK
        varchar name UK
        text description
    }
    EVENTS {
        bigint id PK
        varchar dtype
        varchar title
        text description
        timestamptz start_at
        timestamptz end_at
        varchar status
        numeric base_price
        varchar currency
        bigint venue_id FK
        bigint category_id FK
        bigint organizer_id FK
        timestamptz created_at
    }
    CONCERTS {
        bigint event_id PK, FK
        varchar artist
        varchar genre
    }
    CONFERENCES {
        bigint event_id PK, FK
        text speakers
        text agenda
    }
    TICKET_TYPES {
        bigint id PK
        bigint event_id FK
        varchar name
        numeric price
        int quantity_total
        int quantity_sold
    }
    ORDERS {
        bigint id PK
        bigint user_id FK
        varchar status
        numeric total
        varchar currency
        timestamptz created_at
    }
    TICKETS {
        bigint id PK
        bigint order_id FK
        bigint ticket_type_id FK
        varchar code UK
        varchar holder_name
        numeric price
    }
    REVIEWS {
        bigint id PK
        bigint user_id FK
        bigint event_id FK
        int rating
        text comment
        timestamptz created_at
    }
```

Database constraints back the rules: `CHECK` on status values, prices >= 0, `end_at > start_at`, `quantity_sold <= quantity_total`, rating 1..5; `UNIQUE (event_id, name)` on ticket types and `UNIQUE (user_id, event_id)` on reviews (one review per user per event). `tickets.price` (added in `V3`) stores the price paid, so revenue stays correct if the organizer changes the ticket type price later.

## Roles and permissions

Registration gives `USER`. An admin promotes users with `PUT /api/admin/users/{id}/roles`. "Own" means the caller created the event, placed the order or wrote the review.

| Action | Anonymous | USER | ORGANIZER | ADMIN |
|---|---|---|---|---|
| Read categories, venues, published events, reviews, weather, public stats | yes | yes | yes | yes |
| Edit own profile, password, profile image | no | yes | yes | yes |
| Buy tickets, list own orders and tickets, get recommendations | no | yes | yes | yes |
| Read or cancel an order | no | own | own | any |
| Write a review (PAID ticket, event ended) | no | yes | yes | yes |
| Edit or delete a review | no | own | own | any |
| Create and edit venues | no | no | yes | yes |
| Create events, list own events | no | no | yes | yes |
| See DRAFT/CANCELLED, edit, publish, cancel, delete an event, manage its ticket types | no | no | own events | any |
| Orders, sales and stats of an event | no | no | own events | any |
| Organizer stats | no | no | own | any (`?organizerId=`) |
| Manage categories, delete venues | no | no | no | yes |
| List users, change roles, platform stats | no | no | no | yes |

## API overview

Base URL `http://localhost:8080`. Lists are paginated (`?page=0&size=20&sort=field,asc`) and return a Spring `Page` JSON. Default size is 20, max 50: a bigger `size` is clamped to 50 (`spring.data.web.pageable.max-page-size`). "Owner" below means the organizer of the event.

### Auth and users

| Method | Path | Role | Description |
|---|---|---|---|
| POST | `/api/auth/register` | public | Register (201, returns the user) |
| POST | `/api/auth/login` | public | Returns `accessToken` |
| GET | `/api/users/me` | logged in | Current user (`profileImageUrl` is a URL like `/api/users/5/image` or `null`) |
| PUT | `/api/users/me` | logged in | Replace `firstName`, `lastName`, `phone`, `birthDate`, `city`, `bio` (missing optional fields become null) |
| PUT | `/api/users/me/password` | logged in | `{currentPassword, newPassword}`: 204, or 400 if the current one is wrong |
| POST | `/api/users/me/image` | logged in | Multipart field `file`. JPEG/PNG/WEBP, max 2 MB (415 / 413). Replaces and deletes the old image |
| DELETE | `/api/users/me/image` | logged in | Remove the profile image |
| GET | `/api/users/{id}/image` | logged in | Image bytes with the right `Content-Type`, 404 if none |
| GET | `/api/admin/users` | ADMIN | Paginated user list |
| PUT | `/api/admin/users/{id}/roles` | ADMIN | Set roles (an admin cannot remove their own ADMIN: 409) |

### Catalog

| Method | Path | Role | Description |
|---|---|---|---|
| GET | `/api/categories` | public | All categories by name |
| POST / PUT | `/api/categories`, `/api/categories/{id}` | ADMIN | Create / update `{name, description}`, 409 if the name exists |
| DELETE | `/api/categories/{id}` | ADMIN | 204, 409 if events use it |
| GET | `/api/venues`, `/api/venues/{id}` | public | List (by name) and detail |
| POST | `/api/venues` | ORGANIZER, ADMIN | `{name, address, city, country, latitude?, longitude?, capacity?}`. Coordinates both or none; without them the address is geocoded with Nominatim (on failure the venue is saved without coordinates) |
| PUT | `/api/venues/{id}` | ORGANIZER, ADMIN | Update; geocodes again only if the address changed and no coordinates are given |
| POST | `/api/venues/{id}/geocode` | ORGANIZER, ADMIN | Geocode again. 422 if no place found, 503 if Nominatim is down |
| DELETE | `/api/venues/{id}` | ADMIN | 204, 409 if events use it |

### Events and ticket types

| Method | Path | Role | Description |
|---|---|---|---|
| GET | `/api/events` | public | Search `PUBLISHED` events. Filters (AND): `q`, `city`, `categoryId`, `type` (`CONCERT`/`CONFERENCE`), `minPrice`, `maxPrice`, `from`, `to` (ISO instants), `organizerId`, `onlyAvailable=true`. `sort` only on `startAt` (default), `basePrice`, `title`, `createdAt`, else 400. Optional `currency` adds `convertedPrice` |
| GET | `/api/events/{id}` | public | Detail. DRAFT/CANCELLED only for owner or ADMIN, otherwise 404. Optional `currency` |
| GET | `/api/events/{id}/weather` | public | Forecast for the event day at the venue (Open-Meteo) |
| GET | `/api/events/mine` | ORGANIZER, ADMIN | Own events, every status |
| POST | `/api/events` | ORGANIZER, ADMIN | Create as `DRAFT`. `type`, `title`, `description`, `startAt` (future), `endAt`, `basePrice`, `currency` (default `EUR`), `venueId`, `categoryId`; concert: `artist`, `genre`; conference: `speakers`, `agenda` |
| PUT | `/api/events/{id}` | owner, ADMIN | Update; `type` cannot change (400) |
| POST | `/api/events/{id}/publish` | owner, ADMIN | `DRAFT` to `PUBLISHED`, else 409 |
| POST | `/api/events/{id}/cancel` | owner, ADMIN | `PUBLISHED` to `CANCELLED`, else 409 |
| DELETE | `/api/events/{id}` | owner, ADMIN | 204, only `DRAFT` |
| POST | `/api/events/{eventId}/ticket-types` | owner, ADMIN | `{name, price, quantityTotal}`, 409 if the name exists in the event or the event is CANCELLED |
| PUT | `/api/ticket-types/{id}` | owner, ADMIN | 409 if `quantityTotal` < `quantitySold` or the event is CANCELLED |
| DELETE | `/api/ticket-types/{id}` | owner, ADMIN | 204 (also on a CANCELLED event), 409 if tickets were sold |

The event JSON has `type`, the common fields, `venue`, `category`, `organizer` (`id`, `firstName`, `lastName`), `artist`/`genre` or `speakers`/`agenda` (the other pair is `null`), `ticketTypes`, `averageRating`, `reviewCount` and `convertedPrice`.

### Orders and tickets

| Method | Path | Role | Description |
|---|---|---|---|
| POST | `/api/orders` | logged in | `{items: [{ticketTypeId, quantity 1..10}], holderName?}`, max 20 items. One transaction with row locks: 201 with the order (`PAID`, payment simulated) and one ticket per unit (random UUID `code`). 409 if the event is not published, already started or sold out; 400 if items mix currencies |
| GET | `/api/orders/mine` | logged in | Own orders, newest first |
| GET | `/api/orders/{id}` | buyer, ADMIN | Otherwise 404 |
| POST | `/api/orders/{id}/cancel` | buyer, ADMIN | Only `PAID` and only until 24 h before every event in it; tickets go back on sale |
| GET | `/api/tickets/mine` | logged in | Own tickets with event title, start and `orderStatus` |
| GET | `/api/events/{eventId}/orders` | owner, ADMIN | Orders containing tickets of the event |
| GET | `/api/events/{eventId}/sales` | owner, ADMIN | `{ticketsSold, revenue, currency}`, PAID orders only |

### Reviews

| Method | Path | Role | Description |
|---|---|---|---|
| GET | `/api/events/{eventId}/reviews` | public | Newest first, reviewer shown as `Mario R.` |
| POST | `/api/events/{eventId}/reviews` | logged in | `{rating 1..5, comment?}`. 403 without a PAID ticket for the event, 409 if the event has not ended or was already reviewed |
| PUT | `/api/reviews/{id}` | author, ADMIN | Update |
| DELETE | `/api/reviews/{id}` | author, ADMIN | 204 |

### Statistics

Revenue is the sum of `tickets.price` in `PAID` orders. Aggregates return 0, not null.

| Method | Path | Role | Description |
|---|---|---|---|
| GET | `/api/stats/categories` | public | Per category: published events and average `basePrice` |
| GET | `/api/events/trending?limit=10` | public | Upcoming published events ranked by tickets sold in the last 30 days, ties by average rating. `limit` 1..50 |
| GET | `/api/users/me/recommendations` | logged in | Up to 10 upcoming events in categories where the user bought tickets, excluding events already bought |
| GET | `/api/events/{id}/stats` | owner, ADMIN | Tickets sold, revenue, orders, average rating, review count, sell-through per ticket type |
| GET | `/api/organizer/stats` | ORGANIZER, ADMIN | Own totals and one row per event by revenue. ADMIN may pass `?organizerId=` |
| GET | `/api/admin/stats/top-organizers?limit=5` | ADMIN | Organizers by revenue, `limit` 1..50 |
| GET | `/api/admin/stats/sales-by-month?year=2026` | ADMIN | 12 rows (`YYYY-MM`, tickets, revenue), empty months included, months in UTC |

### Other

| Method | Path | Role | Description |
|---|---|---|---|
| GET | `/actuator/health` | public | Health check (also used by the Docker healthcheck) |
| POST | `/graphql` | public, per-field rules | GraphQL endpoint, see [GraphQL](#graphql) |
| GET | `/graphiql` | public | GraphiQL playground (if enabled) |

## Query techniques

| Technique | Endpoint | File |
|---|---|---|
| Spring Data Specification (JPA Criteria), dynamic filters | `GET /api/events` | `backend/src/main/java/it/eventhub/event/EventSpecs.java` |
| Sort whitelist | `GET /api/events`, `GET /api/events/mine` | `EventService.requireSortable` |
| `@EntityGraph` to load venue, category, organizer in one SELECT | event search and detail | `backend/src/main/java/it/eventhub/domain/EventRepository.java` |
| JPQL + interface projection | `/api/events/{id}/stats`, `/api/organizer/stats`, `/api/admin/stats/top-organizers` | `backend/src/main/java/it/eventhub/stats/StatsRepository.java` |
| JPQL + DTO constructor projection (`select new`) | `/api/stats/categories` | `StatsRepository.categoryStats`, `stats/CategoryStatsDto.java` |
| JPQL with subqueries | `/api/users/me/recommendations` | `EventRepository.recommendedFor` |
| Native SQL (CTE, `date_trunc`, `generate_series`) | `/api/admin/stats/sales-by-month`, `/api/events/trending` | `StatsRepository.salesByMonth`, `StatsRepository.trending` |
| Pessimistic lock (`SELECT ... FOR UPDATE`) | `POST /api/orders`, `POST /api/orders/{id}/cancel` | `TicketTypeRepository.findLockedById`, `OrderRepository.findLockedById` |
| Composite indexes for the queries above | | `backend/src/main/resources/db/migration/V4__indexes.sql` |

Hibernate also batches lazy loads (`hibernate.default_batch_fetch_size: 50`) to avoid N+1 queries on paged lists.

## External APIs

Three free public APIs, no API keys. One client class per API in `backend/src/main/java/it/eventhub/external/`. Connect timeout 2 s, read timeout 4 s (`ExternalApiConfig`).

| API | Used for | Endpoints | When it fails |
|---|---|---|---|
| [Nominatim](https://nominatim.org/release-docs/latest/api/Search/) (OpenStreetMap) | Venue address to `latitude`/`longitude` | `POST /api/venues`, `PUT /api/venues/{id}` (automatic when the body has no coordinates), `POST /api/venues/{id}/geocode` | Create/update: venue saved without coordinates (warning in the log). `/geocode`: 503, or 422 if the address is not found |
| [Open-Meteo](https://open-meteo.com/en/docs) | Forecast for the event day at the venue; `outdoorRisk: true` when rain probability >= 60% | `GET /api/events/{id}/weather` | 503. Venue without coordinates or date outside the forecast window (today + 15 days) gives 200 `{available: false, reason}` |
| [Frankfurter](https://frankfurter.dev/) (ECB rates) | `?currency=USD` adds `convertedPrice {amount, currency, rate, rateDate}` to the event and each ticket type | `GET /api/events`, `GET /api/events/{id}` | Events returned with `convertedPrice: null`. Same currency as the event: no call. Bad or unknown currency code: 400 |

In-memory caches (per app instance): forecasts 30 minutes per (latitude, longitude, date), exchange rates 1 hour per currency pair. Errors are not cached.

Nominatim allows at most 1 request per second and wants an identifying `User-Agent`. The app calls it only when a venue is written, keeps calls at least 1 s apart (`app.external.nominatim.min-interval`) and sends `EXTERNAL_USER_AGENT`.

## GraphQL

An extra API next to REST. Schema: `backend/src/main/resources/graphql/schema.graphqls`, resolvers: `backend/src/main/java/it/eventhub/graphql/GraphQlController.java`. The resolvers call the same services as REST, so search, rules and queries are the same.

- Endpoint `POST /graphql`, body `{"query": "...", "variables": {...}}`. GraphQL answers HTTP 200 and puts failures in `errors[]` with `extensions.classification` (`UNAUTHORIZED`, `FORBIDDEN`, `NOT_FOUND`, `BAD_REQUEST`, `CONFLICT`, `INTERNAL_ERROR`).
- GraphiQL at `http://localhost:8080/graphiql`. For protected fields open the Headers tab and paste `{"Authorization": "Bearer <token>"}`.

| Operation | Access | Notes |
|---|---|---|
| `events(filter, page, size, sortBy, direction): EventPage!` | public | PUBLISHED only; filter `q`, `city`, `categoryId`, `type`, `minPrice`, `maxPrice`, `onlyAvailable`; `sortBy` `START_AT`/`BASE_PRICE`/`TITLE`; `size` capped at 50 |
| `event(id): Event` | public | DRAFT/CANCELLED only for owner or ADMIN, otherwise `null` + `NOT_FOUND` |
| `categoryStats: [CategoryStat!]!` | public | Same numbers as `GET /api/stats/categories` |
| `myOrders(page, size): OrderPage!` | logged in | Caller's orders |
| `organizerStats: OrganizerStats` | ORGANIZER, ADMIN | Caller's sales |
| `createReview(eventId, rating, comment): Review!` (mutation) | logged in | Same rules as the REST endpoint |

`Event` is an interface implemented by `Concert` and `Conference`, mirroring the JOINED inheritance; read subtype fields with inline fragments. `ticketTypes`, `reviews`, `averageRating` and `reviewCount` use `@BatchMapping`, so one query loads them for every event in the response. Users expose only `id`, `firstName`, `lastName`. Query depth is limited to 15 (`GraphQlConfig.MAX_DEPTH`).

Search with filter, paging and sort:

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

One event with nested data:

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

My orders and a review (header `Authorization: Bearer <token>`):

```graphql
{
  myOrders(page: 0, size: 10) {
    totalElements
    content { id status total currency createdAt tickets { code eventTitle ticketTypeName } }
  }
}

mutation {
  createReview(eventId: 1, rating: 5, comment: "Great show") { id rating comment reviewer }
}
```

With curl:

```bash
curl -s localhost:8080/graphql -H 'Content-Type: application/json' \
  -d '{"query":"{ categoryStats { name publishedEvents averageBasePrice } }"}'
```

## Frontend (demo)

`frontend/` holds a small Next.js + TypeScript + Tailwind client. It exists only to show the backend features in a browser during the demo (roles, search filters and sorting, weather, currency conversion, orders, reviews, statistics, profile image, GraphQL). The backend works without it, and the graded part of the project is the backend.

How to run, with the backend already up on port 8080 (database running and `.env` loaded with `JWT_SECRET` etc., see [Quick start](#quick-start)):

```bash
cd frontend
npm install
npm run dev        # http://localhost:3000
```

The browser only talks to `localhost:3000`. `frontend/next.config.ts` rewrites `/api/*` and `/graphql` to the backend (`BACKEND_URL`, default `http://localhost:8080`), so no CORS configuration is needed. The JWT is kept in `localStorage` and sent as a Bearer header by `frontend/lib/api.ts`.

Pages: `/` (search and trending), `/events/[id]` (detail, weather, tickets, reviews), `/login`, `/register`, `/tickets` (my orders, cancel), `/profile` (details, password, image), `/organizer` (events, ticket types, venues, sales charts; ORGANIZER or ADMIN), `/admin` (users and roles, platform stats; ADMIN), `/graphql-demo` (three prepared GraphQL queries with the raw response).

Other commands: `npm run build`, `npm start`, `npm run lint`.

## Testing

```bash
cd backend
./mvnw verify
```

The suite has 91 tests. They run against a real PostgreSQL 16, not an in-memory database: the `jdbc:tc:` URL in `backend/src/test/resources/config/application.yml` makes Testcontainers start one throwaway `postgres:16` container for the whole run, Flyway builds the schema from `V1`, and the container is removed at the end. Docker must be running. The dev database is never touched.

What the tests cover (`backend/src/test/java/it/eventhub/`):

- `MigrationsTest`: every migration applies on a clean database.
- `auth/`: registration, login, roles, profile update, password change, image upload (type check by content, size limit).
- `event/`: CRUD, publish/cancel rules, no ticket type changes on a cancelled event, ownership, every search filter, the sort whitelist and the REST page size cap.
- `order/`: purchase, cancel window, sold out; `OrderConcurrencyTest` fires parallel purchases at the last tickets and checks nothing is oversold.
- `review/`, `stats/`: review rules and the numbers returned by every statistics query.
- `external/ExternalApisFlowTest`: the three clients against a fake HTTP server (JDK `HttpServer`), including failures and caching.
- `graphql/GraphQlFlowTest`: queries, inline fragments, per-field security, depth and page size limits, and a SQL statement count that proves there is no N+1.
- `security/JwtServiceTest`, `common/GlobalExceptionHandlerTest`.

The tests never use the network: the three external URLs point to a closed local port unless a test starts the fake server.

## Postman

`postman/EventHub.postman_collection.json` holds 166 requests covering every endpoint (REST, GraphQL, external APIs), each with test scripts. Import it together with `postman/EventHub.postman_environment.json`, set `adminEmail` / `adminPassword` to your `ADMIN_EMAIL` / `ADMIN_PASSWORD`, and run the folders in order (`00 Setup` first).

From the command line, with the app running:

```bash
cd postman
set -a; source ../.env; set +a
npx newman run EventHub.postman_collection.json -e EventHub.postman_environment.json \
  --env-var adminEmail="$ADMIN_EMAIL" --env-var adminPassword="$ADMIN_PASSWORD"
```

Run order, variables and the review happy path (which needs an event in the past) are explained in [`postman/README.md`](postman/README.md).

## Security notes

- Passwords are stored as BCrypt hashes. Password rules: 8 to 72 characters (BCrypt reads at most 72 bytes), at least one letter and one digit.
- JWT is stateless (HS256). The filter still loads the user from the database on each request, so role changes and disabled accounts apply at once.
- `JWT_SECRET` has no default and must be at least 32 bytes; the app does not start otherwise. `.env` is in `.gitignore`.
- Profile images: the type comes from the file's magic bytes, not from the client's `Content-Type`; only JPEG, PNG and WEBP up to 2 MB; the file name is generated by the server (`<userId>-<UUID>.<ext>`) and the disk path is never returned.
- Sorting accepts only whitelisted fields, so a client cannot sort by arbitrary columns.
- REST page size is capped at 50 (`?size=100000` returns 50 items per page), so one request cannot load a whole table.
- Resources the caller may not see (other users' orders, draft events of other organizers) answer 404, so their existence is not revealed.
- GraphQL is open at HTTP level but each protected field has `@PreAuthorize`; query depth is capped and page size is capped at 50. Turn off GraphiQL and introspection in production.
- Ticket purchase locks the ticket type rows (`SELECT ... FOR UPDATE`), and the database `CHECK (quantity_sold <= quantity_total)` is a second guard against overselling.
- Internal errors return a generic message; details go only to the server log.

Known limits:

- Payment is simulated: an order is `PAID` as soon as it is created.
- Tokens stay valid until they expire after a password change; there is no logout or token revocation.
- Revenue sums amounts as they are and assumes one currency (EUR) across events.
- The external API caches and the Nominatim rate limiter live in memory, per app instance.
- There is no endpoint to delete or disable a user account.
- No rate limiting on login.

## Troubleshooting

- Docker not running: `docker compose` cannot connect to the daemon and tests fail with `Could not find a valid Docker environment`. Start Docker Desktop and wait until it is ready.
- `set JWT_SECRET in .env`: compose checks the whole file, so this also blocks `docker compose up -d` (db only). Put a value in `.env`.
- Port 5432 busy (a local PostgreSQL): find it with `lsof -i :5432` and stop it, or change the left side of `"5432:5432"` in `docker-compose.yml` and `DB_URL`. Tests use a random port and are not affected.
- Port 8080 busy (mode 1 and mode 2 running together): `lsof -i :8080` and stop one.
- Testcontainers on macOS cannot find Docker: enable "Allow the default Docker socket to be used" in Docker Desktop (Settings > Advanced), or create `~/.testcontainers.properties` with `docker.host=unix:///Users/<you>/.docker/run/docker.sock`.

## Author

Mattia De Santis, Backend Programming.
