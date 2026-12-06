package it.eventhub.graphql;

import com.fasterxml.jackson.databind.JsonNode;
import graphql.introspection.IntrospectionQuery;
import it.eventhub.ApiTestSupport;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GraphQL over real HTTP (MockMvc POST /graphql, JWT filter included) against the real Postgres. */
class GraphQlFlowTest extends ApiTestSupport {

    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManagerFactory emf;

    @Test
    void eventsFilterPagingAndSort() throws Exception {
        long milano = id(call(post("/api/venues"), orgA, Map.of("name", "Forum", "address", "Via G. di Vittorio 6",
                "city", "Milano", "country", "Italia")).andExpect(status().isCreated()));
        event(orgA, Map.of("title", "Cheap", "basePrice", 30), true);
        event(orgA, Map.of("title", "Mid", "basePrice", 60), true);
        event(orgA, Map.of("title", "Expensive", "basePrice", 90), true);           // over maxPrice
        event(orgA, Map.of("title", "Elsewhere", "basePrice", 40, "venueId", milano), true); // other city
        event(orgA, Map.of("title", "Draft", "basePrice", 50), false);              // never visible

        String q = """
                { events(filter: {city: "verona", categoryId: %d, maxPrice: 70}, page: %d, size: 1,
                         sortBy: BASE_PRICE, direction: DESC) {
                    content { title basePrice } page size totalElements totalPages } }""";
        JsonNode first = data(null, q.formatted(categoryId, 0)).get("events");
        assertThat(first.get("totalElements").asInt()).isEqualTo(2);
        assertThat(first.get("totalPages").asInt()).isEqualTo(2);
        assertThat(first.at("/content/0/title").asText()).isEqualTo("Mid");
        JsonNode second = data(null, q.formatted(categoryId, 1)).get("events");
        assertThat(second.get("page").asInt()).isEqualTo(1);
        assertThat(second.at("/content/0/title").asText()).isEqualTo("Cheap");
    }

    @Test
    void inlineFragmentsReadConcertOrConferenceFields() throws Exception {
        event(orgA, Map.of("title", "A concert", "artist", "Vasco Rossi", "genre", "Rock"), true);
        event(orgA, Map.of("type", "CONFERENCE", "title", "B conference", "speakers", "Ada, Linus"), true);

        JsonNode content = data(null, """
                { events(filter: {categoryId: %d}, sortBy: TITLE) { content {
                    __typename title type
                    ... on Concert { artist genre }
                    ... on Conference { speakers } } } }""".formatted(categoryId)).at("/events/content");
        assertThat(content.at("/0/__typename").asText()).isEqualTo("Concert");
        assertThat(content.at("/0/type").asText()).isEqualTo("CONCERT");
        assertThat(content.at("/0/artist").asText()).isEqualTo("Vasco Rossi");
        assertThat(content.at("/0/speakers").isMissingNode()).isTrue();
        assertThat(content.at("/1/__typename").asText()).isEqualTo("Conference");
        assertThat(content.at("/1/speakers").asText()).isEqualTo("Ada, Linus");
        assertThat(content.at("/1/artist").isMissingNode()).isTrue();
    }

    @Test
    void nestedFieldsReturnReviewsTicketTypesAndRating() throws Exception {
        long eventId = endedEventWithReview();

        JsonNode e = data(null, """
                { event(id: %d) { title averageRating reviewCount
                    venue { city } category { id } organizer { firstName lastName }
                    ticketTypes { name price quantitySold }
                    reviews { rating comment reviewer } } }""".formatted(eventId)).get("event");
        assertThat(e.get("averageRating").asDouble()).isEqualTo(4.0);
        assertThat(e.get("reviewCount").asInt()).isEqualTo(1);
        assertThat(e.at("/venue/city").asText()).isEqualTo("Verona");
        assertThat(e.at("/category/id").asLong()).isEqualTo(categoryId);
        assertThat(e.at("/organizer/lastName").asText()).isEqualTo("org-ord-a");
        assertThat(e.at("/ticketTypes/0/name").asText()).isEqualTo("Standard");
        assertThat(e.at("/ticketTypes/0/quantitySold").asInt()).isEqualTo(1);
        assertThat(e.at("/reviews/0/rating").asInt()).isEqualTo(4);
        assertThat(e.at("/reviews/0/reviewer").asText()).isEqualTo("Test b."); // "Mario R." rule
    }

    @Test
    void organizerHasNoEmailOrPasswordField() throws Exception {
        long eventId = event("EUR", true);
        JsonNode r = gql(null, "{ event(id: %d) { organizer { email } } }".formatted(eventId));
        assertThat(classification(r)).isEqualTo("ValidationError"); // not in the schema at all
    }

    @Test
    void draftIsNeverVisibleToOthers() throws Exception {
        long draft = event(orgA, Map.of("title", "Secret draft"), false);

        JsonNode list = data(null, "{ events(filter: {categoryId: %d}) { totalElements } }".formatted(categoryId));
        assertThat(list.at("/events/totalElements").asInt()).isZero();

        String q = "{ event(id: %d) { title } }".formatted(draft);
        JsonNode anonymous = gql(null, q);
        assertThat(anonymous.at("/data/event").isNull()).isTrue();
        assertThat(classification(anonymous)).isEqualTo("NOT_FOUND");
        assertThat(classification(gql(buyer, q))).isEqualTo("NOT_FOUND");
        assertThat(data(orgA, q).at("/event/title").asText()).isEqualTo("Secret draft"); // the owner sees it
    }

    @Test
    void myOrdersNeedsLoginAndShowsOnlyOwnOrders() throws Exception {
        long eventId = event("EUR", true);
        long type = ticketType(eventId, "Standard", 20, 100);
        long mine = id(call(post("/api/orders"), buyer, order(type, 2)).andExpect(status().isCreated()));
        long notMine = id(call(post("/api/orders"), other, order(type, 1)).andExpect(status().isCreated()));

        String q = "{ myOrders { totalElements content { id total tickets { eventId ticketTypeName } } } }";
        JsonNode anonymous = gql(null, q);
        assertThat(classification(anonymous)).isEqualTo("UNAUTHORIZED");
        assertThat(anonymous.get("data").isNull()).isTrue(); // myOrders is non-null, so the whole data is null

        JsonNode orders = data(buyer, q).get("myOrders");
        List<Long> ids = new ArrayList<>();
        orders.get("content").forEach(o -> ids.add(o.get("id").asLong()));
        assertThat(ids).contains(mine).doesNotContain(notMine);
        assertThat(orders.at("/content/0/tickets/0/eventId").asLong()).isEqualTo(eventId);
    }

    @Test
    void organizerStatsOnlyForOrganizerOrAdmin() throws Exception {
        event("EUR", true);
        String q = "{ organizerStats { eventsCount revenue events { title } } }";
        assertThat(classification(gql(null, q))).isEqualTo("UNAUTHORIZED");
        assertThat(classification(gql(buyer, q))).isEqualTo("FORBIDDEN");
        assertThat(data(orgA, q).at("/organizerStats/eventsCount").asInt()).isEqualTo(1);
    }

    @Test
    void createReviewFollowsTheSameRulesAsRest() throws Exception {
        long eventId = event("EUR", true);
        call(post("/api/orders"), buyer, order(ticketType(eventId, "Standard", 20, 10), 1))
                .andExpect(status().isCreated());
        String m = "mutation { createReview(eventId: %d, rating: %d, comment: \"Bello\") { id rating reviewer } }";

        assertThat(classification(gql(null, m.formatted(eventId, 4)))).isEqualTo("UNAUTHORIZED");
        assertThat(classification(gql(buyer, m.formatted(eventId, 4)))).isEqualTo("CONFLICT"); // not ended yet

        moveEvent(eventId, Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().minus(1, ChronoUnit.DAYS));
        assertThat(classification(gql(other, m.formatted(eventId, 4)))).isEqualTo("FORBIDDEN"); // did not attend
        JsonNode bad = gql(buyer, m.formatted(eventId, 6));
        assertThat(classification(bad)).isEqualTo("BAD_REQUEST");
        assertThat(bad.at("/errors/0/message").asText()).contains("rating");

        JsonNode ok = data(buyer, m.formatted(eventId, 4)).get("createReview");
        assertThat(ok.get("rating").asInt()).isEqualTo(4);
        assertThat(ok.get("reviewer").asText()).isEqualTo("Test b.");
        assertThat(classification(gql(buyer, m.formatted(eventId, 5)))).isEqualTo("CONFLICT"); // only once
    }

    @Test
    void categoryStatsEqualsRest() throws Exception {
        event(orgA, Map.of("basePrice", 30), true);
        event(orgA, Map.of("basePrice", 61), true);
        JsonNode rest = body(call(get("/api/stats/categories"), null, null).andExpect(status().isOk()));
        JsonNode gql = data(null, "{ categoryStats { categoryId name publishedEvents averageBasePrice } }")
                .get("categoryStats");

        assertThat(gql.size()).isEqualTo(rest.size());
        for (int i = 0; i < rest.size(); i++) {
            assertThat(gql.get(i).get("categoryId").asLong()).isEqualTo(rest.get(i).get("categoryId").asLong());
            assertThat(gql.get(i).get("publishedEvents").asLong()).isEqualTo(rest.get(i).get("publishedEvents").asLong());
            assertThat(gql.get(i).get("averageBasePrice").decimalValue())
                    .isEqualByComparingTo(rest.get(i).get("averageBasePrice").decimalValue());
        }
        // sanity: our category is in the list with 2 events, average 45.50
        boolean found = false;
        for (JsonNode r : gql) {
            if (r.get("categoryId").asLong() == categoryId) {
                found = true;
                assertThat(r.get("publishedEvents").asInt()).isEqualTo(2);
                assertThat(r.get("averageBasePrice").decimalValue()).isEqualByComparingTo("45.50");
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    void pageSizeIsCappedAt50() throws Exception {
        JsonNode page = data(null, "{ events(size: 500) { size } tiny: events(size: 0) { size } }");
        assertThat(page.at("/events/size").asInt()).isEqualTo(GraphQlController.MAX_PAGE_SIZE);
        assertThat(page.at("/tiny/size").asInt()).isEqualTo(1);
    }

    @Test
    void tooDeepQueryIsRejectedButGraphiqlIntrospectionWorks() throws Exception {
        // 18 levels: __schema > types > fields > type > ofType x 13 > name
        String deep = "{ __schema { types { fields { type { " + "ofType { ".repeat(13) + "name"
                + " }".repeat(13) + " } } } } }";
        JsonNode r = gql(null, deep);
        assertThat(r.at("/errors/0/message").asText()).contains("depth");
        assertThat(r.path("data").isNull() || r.path("data").isMissingNode()).isTrue();

        JsonNode introspection = gql(null, IntrospectionQuery.INTROSPECTION_QUERY);
        assertThat(introspection.get("errors")).isNull();
        assertThat(introspection.at("/data/__schema/queryType/name").asText()).isEqualTo("Query");
    }

    /** Same number of SQL statements for 2 and for 10 events: reviews/ticketTypes/ratings are batched. */
    @Test
    void noNPlusOneOnNestedEventFields() throws Exception {
        for (int i = 0; i < 10; i++) {
            long id = event(orgA, Map.of("title", "E" + i), true);
            ticketType(id, "Standard", 20, 100);
            ticketType(id, "VIP", 80, 10);
            events.flush();
            jdbc.update("insert into reviews (user_id, event_id, rating, comment) values "
                    + "((select id from users where email = 'buyer@eventhub.it'), ?, 4, 'ok')", id);
        }
        String q = """
                { events(filter: {categoryId: %d}, size: %d) { content {
                    title venue { city } category { name } organizer { firstName }
                    ticketTypes { name } reviews { rating reviewer } averageRating reviewCount } } }""";

        long withTwo = statementsFor(q.formatted(categoryId, 2), 2);
        long withTen = statementsFor(q.formatted(categoryId, 10), 10);
        assertThat(withTen).isEqualTo(withTwo);
        // count + page (venue/category/organizer joined) + ticket types + reviews + 2 rating aggregates
        assertThat(withTen).isLessThanOrEqualTo(6);
    }

    // ---------- helpers ----------

    private long statementsFor(String query, int expectedEvents) throws Exception {
        events.flush(); // pending inserts must not be counted
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.clear();
        JsonNode content = data(null, query).at("/events/content");
        assertThat(content.size()).isEqualTo(expectedEvents);
        content.forEach(e -> {
            assertThat(e.get("ticketTypes").size()).isEqualTo(2);
            assertThat(e.get("reviews").size()).isEqualTo(1);
            assertThat(e.get("reviewCount").asInt()).isEqualTo(1);
        });
        return stats.getPrepareStatementCount();
    }

    private long endedEventWithReview() throws Exception {
        long eventId = event("EUR", true);
        call(post("/api/orders"), buyer, order(ticketType(eventId, "Standard", 20, 10), 1))
                .andExpect(status().isCreated());
        moveEvent(eventId, Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().minus(1, ChronoUnit.DAYS));
        call(post("/api/events/" + eventId + "/reviews"), buyer, Map.of("rating", 4, "comment", "Bello"))
                .andExpect(status().isCreated());
        return eventId;
    }

    /** POST /graphql and the whole JSON answer (data + errors). GraphQL answers HTTP 200 also for errors. */
    private JsonNode gql(String token, String query) throws Exception {
        MockHttpServletRequestBuilder req = post("/graphql").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("query", query)));
        if (token != null) {
            req.header("Authorization", token);
        }
        MvcResult result = mvc.perform(req).andReturn();
        if (result.getRequest().isAsyncStarted()) {
            result = mvc.perform(asyncDispatch(result)).andReturn();
        }
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** "data" of an answer that must have no errors. */
    private JsonNode data(String token, String query) throws Exception {
        JsonNode r = gql(token, query);
        assertThat(r.get("errors")).as("errors: %s", r.get("errors")).isNull();
        return r.get("data");
    }

    private static String classification(JsonNode response) {
        return response.at("/errors/0/extensions/classification").asText();
    }
}
