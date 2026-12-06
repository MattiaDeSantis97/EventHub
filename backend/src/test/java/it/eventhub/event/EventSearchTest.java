package it.eventhub.event;

import com.fasterxml.jackson.databind.JsonNode;
import it.eventhub.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/events filters and sorting (Specification). Assertions only look at the events created here. */
class EventSearchTest extends ApiTestSupport {

    String token;   // unique word, so "q" never matches events of other tests
    String city1;
    String city2;
    long cat2;
    long rock;      // concert, city1, 20, +5d, tickets available
    long summit;    // conference, city1, 50, +15d, sold out, token in the description
    long jazz;      // concert, city2, cat2, 80, +30d
    long blues;     // concert by orgB, city1, 35, +20d
    long draft;     // DRAFT with the token in the title: must never appear
    Set<Long> mine;

    @BeforeEach
    void seed() throws Exception {
        long n = System.nanoTime();
        token = "zq" + n;
        city1 = "Testopoli" + n;
        city2 = "Altrove" + n;
        long venue1 = venue(city1);
        long venue2 = venue(city2);
        cat2 = id(call(post("/api/categories"), admin, Map.of("name", "Cat2-" + n)).andExpect(status().isCreated()));

        rock = event(orgA, Map.of("title", "Rock Night " + token, "basePrice", 20, "venueId", venue1,
                "startAt", in(5), "endAt", in(6)), true);
        summit = event(orgA, Map.of("type", "CONFERENCE", "title", "Java Summit", "description", "Talks about " + token,
                "basePrice", 50, "venueId", venue1, "startAt", in(15), "endAt", in(16)), true);
        jazz = event(orgA, Map.of("title", "Jazz Evening", "basePrice", 80, "venueId", venue2, "categoryId", cat2,
                "startAt", in(30), "endAt", in(31)), true);
        blues = event(orgB, Map.of("title", "Blues", "basePrice", 35, "venueId", venue1,
                "startAt", in(20), "endAt", in(21)), true);
        draft = event(orgA, Map.of("title", "Rock Draft " + token, "basePrice", 20, "venueId", venue1), false);
        mine = Set.of(rock, summit, jazz, blues, draft);

        ticketType(rock, "Standard", 20, 100);
        ticketType(jazz, "Standard", 80, 100);
        ticketType(orgB, blues, "Standard", 35, 100);
        long soldOut = ticketType(summit, "Only one", 50, 1);
        call(post("/api/orders"), buyer, order(soldOut, 1)).andExpect(status().isCreated());
    }

    @Test
    void eachFilterAlone() throws Exception {
        // q: title OR description, case-insensitive; the DRAFT with the same word is not there
        assertThat(found("q=" + token.toUpperCase())).containsExactly(rock, summit);
        assertThat(found("city=" + city1.toLowerCase())).containsExactly(rock, summit, blues);
        assertThat(found("categoryId=" + cat2)).containsExactly(jazz);
        assertThat(found("type=CONFERENCE")).containsExactly(summit);
        assertThat(found("minPrice=50")).containsExactly(summit, jazz);
        assertThat(found("maxPrice=20")).containsExactly(rock);
        assertThat(found("from=" + in(10) + "&to=" + in(25))).containsExactly(summit, blues);
        assertThat(found("organizerId=" + userId(orgB))).containsExactly(blues);
        // summit is sold out, so it is the only one missing
        assertThat(found("onlyAvailable=true")).containsExactly(rock, blues, jazz);
    }

    @Test
    void filtersCombineWithAnd() throws Exception {
        String q = "city=" + city1 + "&categoryId=" + categoryId + "&minPrice=10&maxPrice=40&from=" + in(1) + "&to=" + in(25);
        assertThat(found(q)).containsExactly(rock, blues);
        assertThat(found(q + "&type=CONFERENCE")).isEmpty();
    }

    @Test
    void sortWhitelistAscDesc() throws Exception {
        assertThat(found("sort=basePrice,desc")).containsExactly(jazz, summit, blues, rock);
        assertThat(found("sort=basePrice,asc")).containsExactly(rock, blues, summit, jazz);
        assertThat(found("sort=title,asc")).containsExactly(blues, summit, jazz, rock);
        assertThat(found("")).containsExactly(rock, summit, blues, jazz); // default startAt asc

        call(get("/api/events?sort=organizer.passwordHash"), null, null).andExpect(status().isBadRequest());
        call(get("/api/events?sort=status,desc"), null, null).andExpect(status().isBadRequest());
        call(get("/api/events/mine?sort=nope"), orgA, null).andExpect(status().isBadRequest());
    }

    @Test
    void badParamsAre400AndDraftNeverLeaks() throws Exception {
        call(get("/api/events?type=PARTY"), null, null).andExpect(status().isBadRequest());
        call(get("/api/events?minPrice=abc"), null, null).andExpect(status().isBadRequest());

        JsonNode page = body(call(get("/api/events?size=1000&organizerId=" + userId(orgA)), null, null)
                .andExpect(status().isOk()));
        page.get("content").forEach(e -> assertThat(e.get("status").asText()).isEqualTo("PUBLISHED"));
        assertThat(found("organizerId=" + userId(orgA))).doesNotContain(draft);
    }

    /** Ids of the events created in seed() that the search returns, in response order. */
    private List<Long> found(String query) throws Exception {
        JsonNode page = body(call(get("/api/events?size=1000&" + query), null, null).andExpect(status().isOk()));
        List<Long> ids = new ArrayList<>();
        page.get("content").forEach(e -> {
            if (mine.contains(e.get("id").asLong())) {
                ids.add(e.get("id").asLong());
            }
        });
        return ids;
    }

    private long venue(String city) throws Exception {
        return id(call(post("/api/venues"), orgA, Map.of("name", "V " + city, "address", "Via Roma 1",
                "city", city, "country", "Italia", "capacity", 500)).andExpect(status().isCreated()));
    }

    private long userId(String bearer) throws Exception {
        return id(call(get("/api/users/me"), bearer, null).andExpect(status().isOk()));
    }

    private static String in(int days) {
        return Instant.now().plus(days, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString();
    }
}
