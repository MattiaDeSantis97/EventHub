package it.eventhub.stats;

import com.fasterxml.jackson.databind.JsonNode;
import it.eventhub.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Statistics, trending and recommendations. Exact numbers against orders created here; one cancelled order
 * must never count. Dates of orders and reviews are set with plain SQL inside the test transaction.
 */
class StatsFlowTest extends ApiTestSupport {

    @Autowired JdbcTemplate jdbc;

    long a1;        // orgA, base 30: VIP 100 x10, Standard 20 x100
    long a2;        // orgA, base 60: Standard 50 x10
    long a3;        // orgA, DRAFT, base 1000, no sales
    long b1;        // orgB, base 90: Standard 10 x100
    long o1, o2, o3, o4, o5;

    /**
     * o1 buyer: 2 VIP + 3 Standard of a1 = 260. o2 other: 1 Standard of a1 = 20. o3 other: 1 of a2, CANCELLED.
     * o4 buyer: 5 of b1 = 50. o5 buyer: 2 of a2 = 100. PAID revenue: a1 280, a2 100, orgA 380, orgB 50.
     */
    void seedSales() throws Exception {
        a1 = event(orgA, Map.of("title", "A1", "basePrice", 30), true);
        a2 = event(orgA, Map.of("title", "A2", "basePrice", 60), true);
        a3 = event(orgA, Map.of("title", "A3", "basePrice", 1000), false);
        b1 = event(orgB, Map.of("title", "B1", "basePrice", 90), true);
        long vip = ticketType(a1, "VIP", 100, 10);
        long std = ticketType(a1, "Standard", 20, 100);
        long a2std = ticketType(a2, "Standard", 50, 10);
        long b1std = ticketType(orgB, b1, "Standard", 10, 100);

        o1 = id(call(post("/api/orders"), buyer, Map.of("items", List.of(
                Map.of("ticketTypeId", vip, "quantity", 2), Map.of("ticketTypeId", std, "quantity", 3))))
                .andExpect(status().isCreated()));
        o2 = buy(other, std, 1);
        o3 = buy(other, a2std, 1);
        call(post("/api/orders/" + o3 + "/cancel"), other, null).andExpect(status().isOk());
        o4 = buy(buyer, b1std, 5);
        o5 = buy(buyer, a2std, 2);
    }

    @Test
    void eventStatsAreExact() throws Exception {
        seedSales();
        review("buyer@eventhub.it", a1, 4);
        review("other@eventhub.it", a1, 5);

        call(get("/api/events/" + a1 + "/stats"), orgA, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketsSold").value(6))
                .andExpect(jsonPath("$.revenue").value(280.0))
                .andExpect(jsonPath("$.ordersCount").value(2))
                .andExpect(jsonPath("$.averageRating").value(4.5))
                .andExpect(jsonPath("$.reviewCount").value(2))
                .andExpect(jsonPath("$.ticketTypes[0].name").value("VIP"))
                .andExpect(jsonPath("$.ticketTypes[0].sold").value(2))
                .andExpect(jsonPath("$.ticketTypes[0].sellThroughPercent").value(20.0))
                .andExpect(jsonPath("$.ticketTypes[1].sellThroughPercent").value(4.0));

        // only the cancelled order of a2 is missing: 2 tickets, 100
        call(get("/api/events/" + a2 + "/stats"), admin, null)
                .andExpect(jsonPath("$.ticketsSold").value(2))
                .andExpect(jsonPath("$.revenue").value(100.0))
                .andExpect(jsonPath("$.ordersCount").value(1))
                .andExpect(jsonPath("$.averageRating").doesNotExist())
                .andExpect(jsonPath("$.ticketTypes[0].sellThroughPercent").value(20.0));
    }

    @Test
    void organizerStatsTotalsAndBreakdownByRevenue() throws Exception {
        seedSales();
        call(get("/api/organizer/stats"), orgA, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventsCount").value(3))
                .andExpect(jsonPath("$.ticketsSold").value(8))
                .andExpect(jsonPath("$.revenue").value(380.0))
                .andExpect(jsonPath("$.events[0].eventId").value(a1))
                .andExpect(jsonPath("$.events[0].revenue").value(280.0))
                .andExpect(jsonPath("$.events[1].eventId").value(a2))
                .andExpect(jsonPath("$.events[1].ticketsSold").value(2))
                .andExpect(jsonPath("$.events[2].eventId").value(a3)) // DRAFT, no sales: still listed with 0
                .andExpect(jsonPath("$.events[2].revenue").value(0));

        long orgBId = userId(orgB);
        call(get("/api/organizer/stats?organizerId=" + orgBId), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.organizerId").value(orgBId))
                .andExpect(jsonPath("$.revenue").value(50.0));
    }

    @Test
    void topOrganizersByRevenue() throws Exception {
        seedSales();
        long orgAId = userId(orgA);
        long orgBId = userId(orgB);
        JsonNode rows = body(call(get("/api/admin/stats/top-organizers?limit=50"), admin, null).andExpect(status().isOk()));
        List<Long> order = new ArrayList<>();
        rows.forEach(r -> {
            long id = r.get("organizerId").asLong();
            if (id == orgAId || id == orgBId) {
                order.add(id);
                assertThat(r.get("revenue").decimalValue()).isEqualByComparingTo(id == orgAId ? "380" : "50");
            }
        });
        assertThat(order).containsExactly(orgAId, orgBId);
        call(get("/api/admin/stats/top-organizers?limit=1"), admin, null).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void categoryStatsCountOnlyPublished() throws Exception {
        seedSales();
        long empty = id(call(post("/api/categories"), admin, Map.of("name", "Empty-" + System.nanoTime())));
        JsonNode rows = body(call(get("/api/stats/categories"), null, null).andExpect(status().isOk()));
        rows.forEach(r -> {
            if (r.get("categoryId").asLong() == categoryId) { // a1, a2, b1 published; a3 is DRAFT
                assertThat(r.get("publishedEvents").asLong()).isEqualTo(3);
                assertThat(r.get("averageBasePrice").decimalValue()).isEqualByComparingTo("60.00");
            }
            if (r.get("categoryId").asLong() == empty) {
                assertThat(r.get("publishedEvents").asLong()).isZero();
                assertThat(r.get("averageBasePrice").decimalValue()).isEqualByComparingTo("0");
            }
        });
        assertThat(rows.findValues("categoryId")).extracting(JsonNode::asLong).contains(categoryId, empty);
    }

    @Test
    void salesByMonthHasAllTwelveMonths() throws Exception {
        seedSales();
        createdAt(o1, "2031-03-10T12:00:00Z");
        createdAt(o2, "2031-03-20T12:00:00Z");
        createdAt(o3, "2031-03-05T12:00:00Z"); // cancelled: never counted
        createdAt(o4, "2031-07-01T12:00:00Z");
        createdAt(o5, "2032-01-01T12:00:00Z"); // other year

        call(get("/api/admin/stats/sales-by-month?year=2031"), admin, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(12))
                .andExpect(jsonPath("$[0].month").value("2031-01"))
                .andExpect(jsonPath("$[0].ticketsSold").value(0))
                .andExpect(jsonPath("$[0].revenue").value(0))
                .andExpect(jsonPath("$[2].month").value("2031-03"))
                .andExpect(jsonPath("$[2].ticketsSold").value(6))
                .andExpect(jsonPath("$[2].revenue").value(280.0))
                .andExpect(jsonPath("$[6].ticketsSold").value(5))
                .andExpect(jsonPath("$[6].revenue").value(50.0))
                .andExpect(jsonPath("$[11].month").value("2031-12"))
                .andExpect(jsonPath("$[11].ticketsSold").value(0));

        call(get("/api/admin/stats/sales-by-month?year=1990"), admin, null).andExpect(status().isBadRequest());
        call(get("/api/admin/stats/sales-by-month"), admin, null).andExpect(status().isBadRequest());
    }

    @Test
    void trendingRanksRecentSalesThenRating() throws Exception {
        long t1 = event(orgA, Map.of("title", "T1"), true);
        long t2 = event(orgA, Map.of("title", "T2"), true);
        long t3 = event(orgA, Map.of("title", "T3"), true);
        long t4 = event(orgA, Map.of("title", "T4"), true);
        long t5 = event(orgA, Map.of("title", "T5"), true);
        buy(buyer, ticketType(t1, "S", 10, 100), 3);
        long t2type = ticketType(t2, "S", 10, 100);
        buy(buyer, t2type, 1);
        createdAt(buy(other, t2type, 5), Instant.now().minus(40, ChronoUnit.DAYS).toString()); // outside the window
        createdAt(buy(buyer, ticketType(t3, "S", 10, 100), 4), Instant.now().minus(40, ChronoUnit.DAYS).toString());
        buy(buyer, ticketType(t4, "S", 10, 100), 1);
        review("other@eventhub.it", t4, 5); // same recent sales as t2, better rating
        long cancelled = buy(buyer, ticketType(t5, "S", 10, 100), 2);
        call(post("/api/orders/" + cancelled + "/cancel"), buyer, null).andExpect(status().isOk());

        JsonNode rows = body(call(get("/api/events/trending?limit=50"), null, null).andExpect(status().isOk()));
        Set<Long> mine = Set.of(t1, t2, t3, t4, t5);
        List<Long> order = new ArrayList<>();
        rows.forEach(r -> {
            if (mine.contains(r.get("id").asLong())) {
                order.add(r.get("id").asLong());
                if (r.get("id").asLong() == t2) {
                    assertThat(r.get("ticketsSold").asLong()).isEqualTo(1); // the 5 old tickets do not count
                }
            }
        });
        assertThat(order).containsExactly(t1, t4, t2);
    }

    @Test
    void recommendationsUseBoughtCategoriesAndSkipBoughtEvents() throws Exception {
        long cat2 = id(call(post("/api/categories"), admin, Map.of("name", "Rec-" + System.nanoTime())));
        long bought = event(orgA, Map.of("title", "Bought"), true);
        long sameCategory = event(orgB, Map.of("title", "Same category"), true);
        long otherCategory = event(orgA, Map.of("title", "Other category", "categoryId", cat2), true);
        long draft = event(orgA, Map.of("title", "Draft"), false);
        buy(buyer, ticketType(bought, "S", 10, 100), 1);

        JsonNode recs = body(call(get("/api/users/me/recommendations"), buyer, null).andExpect(status().isOk()));
        assertThat(recs.findValues("id")).extracting(JsonNode::asLong)
                .contains(sameCategory).doesNotContain(bought, otherCategory, draft);
        call(get("/api/users/me/recommendations"), other, null).andExpect(jsonPath("$.length()").value(0));
        call(get("/api/users/me/recommendations"), null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void protectedStatsRoutes() throws Exception {
        long eventId = event("EUR", true);
        String eventStats = "/api/events/" + eventId + "/stats";
        call(get(eventStats), null, null).andExpect(status().isUnauthorized());
        call(get(eventStats), buyer, null).andExpect(status().isForbidden());
        call(get(eventStats), orgB, null).andExpect(status().isForbidden());
        call(get(eventStats), orgA, null).andExpect(status().isOk());
        call(get(eventStats), admin, null).andExpect(status().isOk());
        call(get("/api/events/999999999/stats"), admin, null).andExpect(status().isNotFound());

        call(get("/api/organizer/stats"), null, null).andExpect(status().isUnauthorized());
        call(get("/api/organizer/stats"), buyer, null).andExpect(status().isForbidden());
        call(get("/api/organizer/stats?organizerId=" + userId(orgA)), orgB, null).andExpect(status().isForbidden());

        for (String url : List.of("/api/admin/stats/top-organizers", "/api/admin/stats/sales-by-month?year=2030")) {
            call(get(url), null, null).andExpect(status().isUnauthorized());
            call(get(url), buyer, null).andExpect(status().isForbidden());
            call(get(url), orgA, null).andExpect(status().isForbidden());
            call(get(url), admin, null).andExpect(status().isOk());
        }

        call(get("/api/stats/categories"), null, null).andExpect(status().isOk());
        call(get("/api/events/trending"), null, null).andExpect(status().isOk());
    }

    // ---------- helpers ----------

    private long buy(String token, long ticketTypeId, int qty) throws Exception {
        return id(call(post("/api/orders"), token, order(ticketTypeId, qty)).andExpect(status().isCreated()));
    }

    private long userId(String bearer) throws Exception {
        return id(call(get("/api/users/me"), bearer, null).andExpect(status().isOk()));
    }

    /** Writes pending JPA changes first, then moves the order in time with plain SQL. */
    private void createdAt(long orderId, String instant) {
        events.flush();
        jdbc.update("update orders set created_at = ? where id = ?", Timestamp.from(Instant.parse(instant)), orderId);
    }

    /** Reviews need an ended event through the API; for statistics we insert them directly. */
    private void review(String email, long eventId, int rating) {
        events.flush();
        jdbc.update("insert into reviews (user_id, event_id, rating) values ((select id from users where email = ?), ?, ?)",
                email, eventId, rating);
    }
}
