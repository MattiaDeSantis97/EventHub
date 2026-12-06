# EventHub - Postman collection

Every implemented endpoint is in `EventHub.postman_collection.json` (Postman v2.1): REST, GraphQL and the endpoints that call external APIs (Nominatim, Open-Meteo, Frankfurter). 166 requests, each with a description (what it does, role, expected status), test scripts (`pm.test`) and, for most, a saved example response.

| File | What |
|---|---|
| `EventHub.postman_collection.json` | The collection |
| `EventHub.postman_environment.json` | "EventHub Local" environment: `baseUrl`, `adminEmail`, `adminPassword`, `endedEventId` |
| `files/profile.png` | Small PNG used by the profile image upload |
| `files/not-an-image.txt` | Text file used by the 415 negative case |

## Import

1. Postman > **Import** > select `EventHub.postman_collection.json` and `EventHub.postman_environment.json`.
2. Select the environment **EventHub Local** (top right) and set `adminEmail` / `adminPassword` to the `ADMIN_EMAIL` / `ADMIN_PASSWORD` values of your `.env` (the app creates that admin at startup). Change `baseUrl` if the app does not run on `http://localhost:8080`.
3. File upload: the two upload requests use a relative path (`files/profile.png`). In Postman set **Settings > General > Working directory** to this `postman/` folder, or reselect the file in the request body.

## Run order

Run the folders top to bottom (Collection Runner: right click on the collection > **Run**). Each folder needs the variables stored by the previous ones.

| Folder | Content |
|---|---|
| 00 Setup | Health, admin login, register organizer / organizer2 / user / user2, login each, admin gives ORGANIZER to the two organizers |
| 01 Auth | Register with every field, login, wrong password (401) |
| 02 Users & Profile | Me, update, change password (+ login with the new one), upload / read / delete profile image |
| 03 Admin users | User list, set roles, admin cannot remove own ADMIN (409) |
| 04 Categories | List, create, update, delete |
| 05 Venues | List, create with coordinates, create without (geocoded by Nominatim), geocode retry, get, update, delete |
| 06 Events | Create concert / conference, mine, detail (DRAFT visibility), update, publish, ticket type on the event to cancel (while PUBLISHED), cancel, delete, list with every filter and sort, page size capped at 50, `currency` |
| 07 Ticket types | Create, 409 on the cancelled event, update, delete, `onlyAvailable` before/after |
| 08 Orders & tickets | Create order, get (buyer, admin), mine, my tickets, cancel, orders and sales of an event |
| 09 Reviews | List, 409 before the end, 403 without ticket, happy path (see Known limits), update, delete |
| 10 Stats | Event stats, organizer stats (own and admin `organizerId`), top organizers, sales by month, categories, trending, recommendations |
| 11 External APIs | Weather (forecast and "outside window"), currency conversion (GBP, same currency, USD list, bad codes) |
| 12 GraphQL | `events` (filter, paging, sort, inline fragments), `event`, `categoryStats`, `myOrders`, `organizerStats`, `createReview`, error examples |
| 13 Negative cases | 401, 403, 400 (validation), 404, 409, 415 |

The collection can run again on the same database: 00 Setup creates `runId` (= `Date.now()`) and every email, category, venue and event title gets it as suffix. Filters that count results are scoped to the run (`q={{runId}}`, the run's `categoryId`, ...).

## Variables

Set by you (environment or collection variables):

| Variable | Value |
|---|---|
| `baseUrl` | `http://localhost:8080` |
| `adminEmail`, `adminPassword` | `ADMIN_EMAIL` / `ADMIN_PASSWORD` of the running app (never commit real values) |
| `userPassword`, `userNewPassword` | Throwaway passwords of the test accounts (`DevPassw0rd1` / `DevPassw0rd2`, collection variables) |
| `endedEventId` | Empty by default. Optional, see Known limits |

Set by the test scripts (collection variables): tokens `adminToken`, `organizerToken`, `organizer2Token`, `userToken`, `user2Token`, `guestToken`; ids `adminId`, `organizerId`, `organizer2Id`, `userId`, `user2Id`, `categoryId`, `venueId`, `venueNoCoordsId`, `concertId`, `conferenceId`, `reviewEventId`, `cancelEventId`, `draftEventId`, `standardTypeId`, `vipTypeId`, `backstageTypeId`, `passTypeId`, `seatTypeId`, `cancelledTypeId`, `orderId`, `ticketId`, `cancelOrderId`, `reviewId`, ...; dates `concertStart`, `conferenceStart`, ... (relative to now, events must start in the future).

## Roles and tokens

1. `Admin login` stores `adminToken`.
2. Each `Register ...` stores the user id, each `Login ...` stores `<role>Token`.
3. `Admin sets organizer roles` gives ORGANIZER to `organizer` and `organizer2`. Roles are read from the database on every request, so the tokens already issued get the new role at once.
4. Every request has its own auth: `Bearer {{adminToken}}`, `{{organizerToken}}`, `{{userToken}}`, ... or **No Auth** for public endpoints. `organizer2` and `user2` are used to show "has the role but is not the owner" (403/404).

## Newman (command line)

From the repository root, with the app running and the database up:

```bash
cd postman
set -a; source ../.env; set +a      # ADMIN_EMAIL / ADMIN_PASSWORD
npx newman run EventHub.postman_collection.json \
  -e EventHub.postman_environment.json \
  --env-var adminEmail="$ADMIN_EMAIL" --env-var adminPassword="$ADMIN_PASSWORD"
```

Run it from `postman/` (or add `--working-dir postman`) so `files/profile.png` is found. Add `--env-var baseUrl=http://localhost:8081` for another port. `--reporters cli,json --reporter-json-export result.json` saves the full result. `npx` downloads Newman on first use, no global install (tested with Newman 6.2.3).

## Known limits

**Review happy path.** A review needs a ticket in a PAID order and an event that has already ended. The API only accepts events that start in the future and only sells tickets before the start, so on a fresh run no event has ended and `POST /api/events/{id}/reviews` correctly answers **409** `The event has not ended yet`. The collection does not need database access to be green:

- `endedEventId` empty (default): the happy-path requests target the review concert and expect the documented answers (POST review 409, PUT/DELETE review 404 because no review exists, GraphQL `createReview` error `CONFLICT`).
- `endedEventId` set: they target that event and expect 201 / 200 / 403 / 204 and `data.createReview`.

To see the happy path on a dev database (dev only, there is no endpoint for this on purpose):

1. Run the whole collection once. Note `reviewEventId` (collection variable, "Jazz Evening" concert: `user` and `user2` have a PAID ticket for it).
2. Move that event to the past directly in the dev database:
   ```bash
   docker compose exec -T db psql -U eventhub -d eventhub -c \
     "UPDATE events SET start_at = now() - interval '2 days', end_at = now() - interval '2 days' + interval '2 hours' WHERE id = <reviewEventId>;"
   ```
3. Set `endedEventId` = `<reviewEventId>` and run only **09 Reviews** and **12 GraphQL** again. In the Postman app the collection variables (tokens, ids) are kept between runs.

With Newman, collection variables are not kept between two runs. Verification used for this collection: a local, uncommitted copy of the collection with a collection-level script that copies every collection variable into the environment; run 1 = whole collection with `--export-environment env.json`; then the `UPDATE` above; run 2 = `-e env.json --folder "09 Reviews" --folder "12 GraphQL" --env-var endedEventId=<reviewEventId>`.

**External APIs.** Nominatim, Open-Meteo and Frankfurter are real network calls. When one is down the app degrades as documented (venue saved without coordinates, weather 503, `convertedPrice: null`) and the tests accept those answers.

**Saved examples.** Recorded from a local run: ids, dates and `runId` suffixes will differ on your machine; tokens are replaced with `<jwt>`.
