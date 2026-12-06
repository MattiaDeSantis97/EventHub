package it.eventhub.external;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import it.eventhub.ApiTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Nominatim, Open-Meteo and Frankfurter against a fake HTTP server on localhost (JDK HttpServer):
 * no network needed. One server answers all three APIs (their paths are different).
 * Each test sets the answer it needs with reply(path, status, body); hits(path) counts the calls.
 */
class ExternalApisFlowTest extends ApiTestSupport {

    static final String SEARCH = "/search";
    static final String FORECAST = "/v1/forecast";
    static final String RATES = "/v2/rates";

    record Reply(int status, String body, long delayMs) {
    }

    static final Map<String, Reply> replies = new ConcurrentHashMap<>();
    static final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
    static final Map<String, String> lastQuery = new ConcurrentHashMap<>();
    static final Map<String, String> lastUserAgent = new ConcurrentHashMap<>();
    static final HttpServer server = startServer();

    @Autowired OpenMeteoClient openMeteo;
    @Autowired FrankfurterClient frankfurter;

    @DynamicPropertySource
    static void pointClientsToFakeServer(DynamicPropertyRegistry registry) {
        String url = "http://127.0.0.1:" + server.getAddress().getPort();
        registry.add("app.external.nominatim.base-url", () -> url);
        registry.add("app.external.open-meteo.base-url", () -> url);
        registry.add("app.external.frankfurter.base-url", () -> url);
        registry.add("app.external.read-timeout", () -> "500ms"); // the "slow" replies wait 1.5s
    }

    // Runs after ApiTestSupport created the test venue (geocoded with the default Nominatim reply).
    @BeforeEach
    void resetFakeServer() {
        hits.clear();
        openMeteo.clearCache();
        frankfurter.clearCache();
    }

    @AfterEach
    void defaultReplies() {
        replies.clear();
    }

    // ---------- Nominatim ----------

    @Test
    void venueWithoutCoordinatesIsGeocodedOnCreate() throws Exception {
        long id = id(call(post("/api/venues"), orgA, venue("Via Roma 1", "Torino"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").value(45.438))
                .andExpect(jsonPath("$.longitude").value(10.9938)));
        assertThat(id).isPositive();
        assertThat(hits(SEARCH)).isEqualTo(1);
        assertThat(lastQuery.get(SEARCH)).contains("q=Via Roma 1, Torino, Italia").contains("format=jsonv2");
        assertThat(lastUserAgent.get(SEARCH)).isEqualTo("EventHubUniversityProject/1.0");
    }

    @Test
    void coordinatesGivenByClientAreKeptAndNominatimIsNotCalled() throws Exception {
        Map<String, Object> body = venue("Via Roma 1", "Torino");
        body.put("latitude", 45.07);
        body.put("longitude", 7.68);
        call(post("/api/venues"), orgA, body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").value(45.07))
                .andExpect(jsonPath("$.longitude").value(7.68));
        assertThat(hits(SEARCH)).isZero();

        body.remove("longitude"); // only one of the two -> 400
        call(post("/api/venues"), orgA, body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.coordinatesComplete").exists());
    }

    @Test
    void updateGeocodesAgainOnlyWhenTheAddressChanges() throws Exception {
        // same address, new name, no coordinates in the body: old coordinates kept, no call
        Map<String, Object> renamed = venue("Piazza Bra 1", "Verona");
        renamed.put("name", "Arena di Verona");
        call(put("/api/venues/" + venueId), orgA, renamed)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude").value(45.438));
        assertThat(hits(SEARCH)).isZero();

        reply(SEARCH, 200, place(41.89, 12.49));
        call(put("/api/venues/" + venueId), orgA, venue("Piazza del Colosseo 1", "Roma"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude").value(41.89))
                .andExpect(jsonPath("$.longitude").value(12.49));
        assertThat(hits(SEARCH)).isEqualTo(1);
    }

    @Test
    void venueIsSavedWithoutCoordinatesWhenGeocodingFindsNothingOrFails() throws Exception {
        String[][] badReplies = {{"200", "[]"}, {"200", "{\"not\":\"an array\"}"}, {"500", "oops"}};
        for (String[] r : badReplies) {
            reply(SEARCH, Integer.parseInt(r[0]), r[1]);
            call(post("/api/venues"), orgA, venue("Via Nessuna 0", "Atlantide"))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.latitude").doesNotExist())
                    .andExpect(jsonPath("$.longitude").doesNotExist());
        }
        slow(SEARCH);
        call(post("/api/venues"), orgA, venue("Via Lenta 1", "Torino"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.latitude").doesNotExist());
    }

    @Test
    void geocodeEndpointRetriesOnDemand() throws Exception {
        reply(SEARCH, 200, place(41.89, 12.49));
        call(post("/api/venues/" + venueId + "/geocode"), orgA, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude").value(41.89));

        reply(SEARCH, 200, "[]");
        call(post("/api/venues/" + venueId + "/geocode"), orgA, null).andExpect(status().isUnprocessableEntity());

        reply(SEARCH, 503, "down");
        call(post("/api/venues/" + venueId + "/geocode"), admin, null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value("Geocoding service is not available, try again later"));

        call(post("/api/venues/" + venueId + "/geocode"), buyer, null).andExpect(status().isForbidden());
        call(post("/api/venues/" + venueId + "/geocode"), null, null).andExpect(status().isUnauthorized());
    }

    // ---------- Open-Meteo ----------

    @Test
    void weatherForPublishedEventIsPublic() throws Exception {
        long eventId = event("EUR", true); // 10 days from now, venue geocoded at 45.438, 10.9938
        String date = eventDate(eventId);
        reply(FORECAST, 200, forecast(date, 61, 12.5, 4.0, 20));

        call(get("/api/events/" + eventId + "/weather"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.date").value(date))
                .andExpect(jsonPath("$.tempMax").value(12.5))
                .andExpect(jsonPath("$.tempMin").value(4.0))
                .andExpect(jsonPath("$.precipitationProbability").value(20))
                .andExpect(jsonPath("$.weatherDescription").value("Rain"))
                .andExpect(jsonPath("$.outdoorRisk").value(false))
                .andExpect(jsonPath("$.source").value("open-meteo"))
                .andExpect(jsonPath("$.reason").doesNotExist());
        assertThat(lastQuery.get(FORECAST)).contains("latitude=45.438", "longitude=10.9938",
                "start_date=" + date, "end_date=" + date, "timezone=UTC");
    }

    @Test
    void outdoorRiskWhenRainProbabilityIsAtLeast60() throws Exception {
        long eventId = event("EUR", true);
        reply(FORECAST, 200, forecast(eventDate(eventId), 95, 20.0, 15.0, 60));
        call(get("/api/events/" + eventId + "/weather"), null, null)
                .andExpect(jsonPath("$.outdoorRisk").value(true))
                .andExpect(jsonPath("$.weatherDescription").value("Thunderstorm"));
    }

    @Test
    void weatherIsCachedPerPlaceAndDate() throws Exception {
        long eventId = event("EUR", true);
        reply(FORECAST, 200, forecast(eventDate(eventId), 0, 10.0, 2.0, 0));
        call(get("/api/events/" + eventId + "/weather"), null, null).andExpect(status().isOk());
        call(get("/api/events/" + eventId + "/weather"), null, null)
                .andExpect(jsonPath("$.weatherDescription").value("Clear sky"));
        assertThat(hits(FORECAST)).isEqualTo(1);
    }

    @Test
    void weatherNotAvailableOutsideTheForecastWindowOrWithoutCoordinates() throws Exception {
        Map<String, Object> far = new HashMap<>();
        far.put("startAt", Instant.now().plus(30, ChronoUnit.DAYS).toString());
        far.put("endAt", Instant.now().plus(30, ChronoUnit.DAYS).plus(2, ChronoUnit.HOURS).toString());
        long farEvent = event(orgA, far, true);
        call(get("/api/events/" + farEvent + "/weather"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("Forecast not available for this date"))
                .andExpect(jsonPath("$.tempMax").doesNotExist());

        reply(SEARCH, 200, "[]");
        long noCoords = id(call(post("/api/venues"), orgA, venue("Via Nessuna 0", "Atlantide")));
        long event = event(orgA, Map.of("venueId", noCoords), true);
        call(get("/api/events/" + event + "/weather"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.reason").value("Venue has no coordinates"));
        assertThat(hits(FORECAST)).isZero();
    }

    @Test
    void weatherIs503WhenOpenMeteoFailsOrIsSlow() throws Exception {
        long eventId = event("EUR", true);
        reply(FORECAST, 500, "{\"error\":true}");
        call(get("/api/events/" + eventId + "/weather"), null, null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Weather service is not available, try again later"));

        reply(FORECAST, 200, "{\"latitude\":45.4}"); // no "daily" block
        call(get("/api/events/" + eventId + "/weather"), null, null).andExpect(status().isServiceUnavailable());

        slow(FORECAST);
        call(get("/api/events/" + eventId + "/weather"), null, null).andExpect(status().isServiceUnavailable());
    }

    @Test
    void weatherFollowsEventVisibility() throws Exception {
        long draft = event("EUR", false);
        call(get("/api/events/" + draft + "/weather"), null, null).andExpect(status().isNotFound());
        call(get("/api/events/" + draft + "/weather"), orgB, null).andExpect(status().isNotFound());
        assertThat(hits(FORECAST)).isZero();
    }

    // ---------- Frankfurter ----------

    @Test
    void pricesAreConvertedInDetailAndList() throws Exception {
        long eventId = event("EUR", true); // basePrice 30 EUR
        ticketType(eventId, "VIP", 99.99, 10);
        reply(RATES, 200, rate("USD", "1.0821"));

        call(get("/api/events/" + eventId + "?currency=USD"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basePrice").value(30))
                .andExpect(jsonPath("$.convertedPrice.amount").value(32.46))
                .andExpect(jsonPath("$.convertedPrice.currency").value("USD"))
                .andExpect(jsonPath("$.convertedPrice.rate").value(1.0821))
                .andExpect(jsonPath("$.convertedPrice.rateDate").value("2026-12-07"))
                .andExpect(jsonPath("$.ticketTypes[0].convertedPrice.amount").value(108.20));
        assertThat(lastQuery.get(RATES)).isEqualTo("base=EUR&quotes=USD");

        JsonNode page = body(call(get("/api/events?size=1000&currency=USD"), null, null).andExpect(status().isOk()));
        JsonNode mine = null;
        for (JsonNode e : page.get("content")) {
            if (e.get("id").asLong() == eventId) {
                mine = e;
            }
        }
        assertThat(mine).isNotNull();
        assertThat(mine.get("convertedPrice").get("amount").decimalValue()).isEqualByComparingTo("32.46");
        assertThat(mine.get("ticketTypes").get(0).get("convertedPrice").get("amount").decimalValue())
                .isEqualByComparingTo("108.20");
    }

    @Test
    void sameCurrencyOrNoCurrencyDoesNotCallFrankfurter() throws Exception {
        long eventId = event("EUR", true);
        call(get("/api/events/" + eventId + "?currency=EUR"), null, null)
                .andExpect(jsonPath("$.convertedPrice.amount").value(30))
                .andExpect(jsonPath("$.convertedPrice.rate").value(1));
        call(get("/api/events/" + eventId), null, null)
                .andExpect(jsonPath("$.convertedPrice").isEmpty());
        assertThat(hits(RATES)).isZero();
    }

    @Test
    void invalidOrUnsupportedCurrencyIs400() throws Exception {
        long eventId = event("EUR", true);
        call(get("/api/events/" + eventId + "?currency=usd"), null, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("currency must be a 3-letter ISO 4217 code in uppercase, like USD"));
        call(get("/api/events?currency=DOLLARS"), null, null).andExpect(status().isBadRequest());
        assertThat(hits(RATES)).isZero();

        reply(RATES, 422, "{\"status\":422,\"message\":\"invalid currency: XYZ\"}");
        call(get("/api/events/" + eventId + "?currency=XYZ"), null, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Currency XYZ is not supported"));
    }

    @Test
    void frankfurterDownStillReturnsEventsWithoutConversion() throws Exception {
        long eventId = event("EUR", true);
        reply(RATES, 500, "down");
        call(get("/api/events/" + eventId + "?currency=USD"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Vasco Live"))
                .andExpect(jsonPath("$.convertedPrice").isEmpty());

        slow(RATES);
        call(get("/api/events/" + eventId + "?currency=GBP"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.convertedPrice").isEmpty());

        reply(RATES, 200, "[]");
        call(get("/api/events/" + eventId + "?currency=CHF"), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.convertedPrice").isEmpty());
    }

    @Test
    void ratesAreCached() throws Exception {
        long eventId = event("EUR", true);
        reply(RATES, 200, rate("USD", "1.0821"));
        call(get("/api/events/" + eventId + "?currency=USD"), null, null).andExpect(status().isOk());
        call(get("/api/events/" + eventId + "?currency=USD"), null, null)
                .andExpect(jsonPath("$.convertedPrice.amount").value(32.46));
        assertThat(hits(RATES)).isEqualTo(1);
    }

    // ---------- helpers ----------

    Map<String, Object> venue(String address, String city) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", "Test venue");
        m.put("address", address);
        m.put("city", city);
        m.put("country", "Italia");
        m.put("capacity", 1000);
        return m;
    }

    String eventDate(long eventId) {
        Instant start = events.findById(eventId).orElseThrow().getStartAt();
        return LocalDate.ofInstant(start, ZoneOffset.UTC).toString();
    }

    static String place(double lat, double lon) {
        // Same shape as the real API: lat/lon are strings.
        return "[{\"place_id\":1,\"lat\":\"" + lat + "\",\"lon\":\"" + lon + "\",\"display_name\":\"Test\"}]";
    }

    static String forecast(String date, int code, double max, double min, int rain) {
        return "{\"latitude\":45.42,\"longitude\":10.98,\"timezone\":\"GMT\",\"daily\":{\"time\":[\"" + date + "\"],"
                + "\"weather_code\":[" + code + "],\"temperature_2m_max\":[" + max + "],"
                + "\"temperature_2m_min\":[" + min + "],\"precipitation_probability_max\":[" + rain + "]}}";
    }

    static String rate(String quote, String rate) {
        return "[{\"date\":\"2026-12-07\",\"base\":\"EUR\",\"quote\":\"" + quote + "\",\"rate\":" + rate + "}]";
    }

    static void reply(String path, int status, String body) {
        replies.put(path, new Reply(status, body, 0));
    }

    /** Answers after 1.5s: longer than the 500ms read timeout set above. */
    static void slow(String path) {
        replies.put(path, new Reply(200, "[]", 1500));
    }

    static int hits(String path) {
        AtomicInteger n = hits.get(path);
        return n == null ? 0 : n.get();
    }

    static HttpServer startServer() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            s.createContext("/", exchange -> {
                String path = exchange.getRequestURI().getPath();
                hits.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
                lastQuery.put(path, String.valueOf(exchange.getRequestURI().getQuery())); // decoded
                lastUserAgent.put(path, String.valueOf(exchange.getRequestHeaders().getFirst("User-Agent")));
                // Default for Nominatim: Piazza Bra, Verona (used by the venue of ApiTestSupport).
                Reply r = replies.getOrDefault(path, SEARCH.equals(path)
                        ? new Reply(200, place(45.438, 10.9938), 0) : new Reply(404, "{}", 0));
                try {
                    Thread.sleep(r.delayMs());
                    byte[] bytes = r.body().getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/json");
                    exchange.sendResponseHeaders(r.status(), bytes.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(bytes);
                    }
                } catch (IOException | InterruptedException e) {
                    // the client already gave up (timeout): nothing to answer
                } finally {
                    exchange.close();
                }
            });
            s.setExecutor(Executors.newCachedThreadPool()); // a slow reply must not block the others
            s.start();
            return s;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
