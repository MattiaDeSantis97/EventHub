package it.eventhub;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.eventhub.auth.UserService;
import it.eventhub.domain.Event;
import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Role;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base for the order and review MockMvc tests: real Postgres, each test in a transaction that is rolled back.
 * Gives users (admin, two organizers, buyer, other), a venue, a category and small helpers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public abstract class ApiTestSupport {

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected UserService userService;
    @Autowired protected EventRepository events;

    protected String admin;
    protected String orgA;
    protected String orgB;
    protected String buyer;
    protected String other;
    protected long venueId;
    protected long categoryId;

    @BeforeEach
    void setUpUsersAndCatalog() throws Exception {
        admin = TestUsers.bearer(userService, "admin-ord@eventhub.it", Role.Name.ADMIN);
        orgA = TestUsers.bearer(userService, "org-ord-a@eventhub.it", Role.Name.ORGANIZER);
        orgB = TestUsers.bearer(userService, "org-ord-b@eventhub.it", Role.Name.ORGANIZER);
        buyer = TestUsers.bearer(userService, "buyer@eventhub.it", Role.Name.USER);
        other = TestUsers.bearer(userService, "other@eventhub.it", Role.Name.USER);
        venueId = id(call(post("/api/venues"), orgA, Map.of("name", "Arena", "address", "Piazza Bra 1",
                "city", "Verona", "country", "Italia", "capacity", 15000)).andExpect(status().isCreated()));
        categoryId = id(call(post("/api/categories"), admin, Map.of("name", "Test-" + System.nanoTime()))
                .andExpect(status().isCreated()));
    }

    protected ResultActions call(MockHttpServletRequestBuilder req, String token, Object body) throws Exception {
        if (token != null) {
            req.header("Authorization", token);
        }
        if (body != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(req);
    }

    protected JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    protected long id(ResultActions result) throws Exception {
        return body(result).get("id").asLong();
    }

    /** Concert owned by orgA, 10 days from now. Published if asked. */
    protected long event(String currency, boolean publish) throws Exception {
        return event(orgA, Map.of("currency", currency), publish);
    }

    /** Concert "Vasco Live" 10 days from now, 30 EUR, test venue and category; "overrides" replaces any field. */
    protected long event(String token, Map<String, Object> overrides, boolean publish) throws Exception {
        Map<String, Object> m = new HashMap<>();
        m.put("type", "CONCERT");
        m.put("title", "Vasco Live");
        m.put("startAt", Instant.now().plus(10, ChronoUnit.DAYS).toString());
        m.put("endAt", Instant.now().plus(10, ChronoUnit.DAYS).plus(3, ChronoUnit.HOURS).toString());
        m.put("basePrice", 30);
        m.put("currency", "EUR");
        m.put("venueId", venueId);
        m.put("categoryId", categoryId);
        m.put("artist", "Vasco Rossi");
        m.putAll(overrides);
        long id = id(call(post("/api/events"), token, m).andExpect(status().isCreated()));
        if (publish) {
            call(post("/api/events/" + id + "/publish"), token, null).andExpect(status().isOk());
        }
        return id;
    }

    protected long ticketType(long eventId, String name, double price, int total) throws Exception {
        return ticketType(orgA, eventId, name, price, total);
    }

    protected long ticketType(String token, long eventId, String name, double price, int total) throws Exception {
        return id(call(post("/api/events/" + eventId + "/ticket-types"), token,
                Map.of("name", name, "price", price, "quantityTotal", total)).andExpect(status().isCreated()));
    }

    /** body for POST /api/orders with one item. */
    protected Map<String, Object> order(long ticketTypeId, int quantity) {
        return Map.of("items", List.of(Map.of("ticketTypeId", ticketTypeId, "quantity", quantity)));
    }

    /** The API refuses past dates, so tests move an event in time directly in the DB (same transaction). */
    protected void moveEvent(long eventId, Instant start, Instant end) {
        Event e = events.findById(eventId).orElseThrow();
        e.setStartAt(start);
        e.setEndAt(end);
        events.saveAndFlush(e);
    }
}
