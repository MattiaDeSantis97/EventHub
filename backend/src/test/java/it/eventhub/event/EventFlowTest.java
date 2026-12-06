package it.eventhub.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import it.eventhub.TestUsers;
import it.eventhub.auth.UserService;
import it.eventhub.domain.Role;
import it.eventhub.domain.TicketType;
import it.eventhub.domain.TicketTypeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Real Postgres; each test runs in a transaction that is rolled back.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EventFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserService userService;
    @Autowired TicketTypeRepository ticketTypes;

    String admin;
    String orgA;
    String orgB;
    String user;
    long venueId;
    long categoryId;

    @BeforeEach
    void setUp() throws Exception {
        admin = TestUsers.bearer(userService, "admin-ev@eventhub.it", Role.Name.ADMIN);
        orgA = TestUsers.bearer(userService, "orga@eventhub.it", Role.Name.ORGANIZER);
        orgB = TestUsers.bearer(userService, "orgb@eventhub.it", Role.Name.ORGANIZER);
        user = TestUsers.bearer(userService, "plain@eventhub.it", Role.Name.USER);
        venueId = id(call(post("/api/venues"), orgA, Map.of("name", "Arena", "address", "Piazza Bra 1",
                "city", "Verona", "country", "Italia", "latitude", 45.43, "longitude", 10.99, "capacity", 15000))
                .andExpect(status().isCreated()));
        categoryId = id(call(post("/api/categories"), admin, Map.of("name", "Test-" + System.nanoTime()))
                .andExpect(status().isCreated()));
    }

    // ---------- helpers ----------

    ResultActions call(MockHttpServletRequestBuilder req, String token, Object body) throws Exception {
        if (token != null) {
            req.header("Authorization", token);
        }
        if (body != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(req);
    }

    long id(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("id").asLong();
    }

    Map<String, Object> concert() {
        Map<String, Object> m = new HashMap<>();
        m.put("type", "CONCERT");
        m.put("title", "Vasco Live");
        m.put("startAt", Instant.now().plus(10, ChronoUnit.DAYS).toString());
        m.put("endAt", Instant.now().plus(10, ChronoUnit.DAYS).plus(3, ChronoUnit.HOURS).toString());
        m.put("basePrice", 49.90);
        m.put("venueId", venueId);
        m.put("categoryId", categoryId);
        m.put("artist", "Vasco Rossi");
        m.put("genre", "Rock");
        return m;
    }

    long createEvent(String token) throws Exception {
        return id(call(post("/api/events"), token, concert()).andExpect(status().isCreated()));
    }

    // ---------- tests ----------

    @Test
    void organizerCreatesConcertAndConferenceAsDraft() throws Exception {
        call(post("/api/events"), orgA, concert())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CONCERT"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.artist").value("Vasco Rossi"))
                .andExpect(jsonPath("$.speakers").doesNotExist())
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.venue.city").value("Verona"))
                .andExpect(jsonPath("$.category.id").value(categoryId))
                .andExpect(jsonPath("$.organizer.lastName").value("orga"))
                .andExpect(jsonPath("$.organizer.email").doesNotExist())
                .andExpect(jsonPath("$.ticketTypes").isEmpty());

        Map<String, Object> conf = concert();
        conf.put("type", "CONFERENCE");
        conf.remove("artist");
        conf.put("speakers", "Ada Lovelace");
        conf.put("agenda", "09:00 Keynote");
        call(post("/api/events"), orgA, conf)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CONFERENCE"))
                .andExpect(jsonPath("$.speakers").value("Ada Lovelace"))
                .andExpect(jsonPath("$.artist").doesNotExist());
    }

    @Test
    void userCannotCreateEventAndAnonymousIs401() throws Exception {
        call(post("/api/events"), user, concert()).andExpect(status().isForbidden());
        call(post("/api/events"), null, concert()).andExpect(status().isUnauthorized());
    }

    @Test
    void invalidEventIs400AndMissingVenueIs404() throws Exception {
        Map<String, Object> bad = concert();
        bad.put("startAt", Instant.now().minus(1, ChronoUnit.DAYS).toString());
        bad.put("endAt", Instant.now().minus(2, ChronoUnit.DAYS).toString());
        bad.put("basePrice", -1);
        bad.remove("artist");
        call(post("/api/events"), orgA, bad)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.startAt").exists())
                .andExpect(jsonPath("$.details.endAfterStart").exists())
                .andExpect(jsonPath("$.details.basePrice").exists())
                .andExpect(jsonPath("$.details.artistGiven").exists());

        Map<String, Object> noVenue = concert();
        noVenue.put("venueId", 999_999_999);
        call(post("/api/events"), orgA, noVenue).andExpect(status().isNotFound());
    }

    @Test
    void publicListShowsOnlyPublishedAndDraftIsHidden() throws Exception {
        long draft = createEvent(orgA);
        long published = createEvent(orgA);
        call(post("/api/events/" + published + "/publish"), orgA, null).andExpect(status().isOk());

        JsonNode page = json.readTree(call(get("/api/events?size=1000"), null, null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        List<JsonNode> content = new ArrayList<>();
        page.get("content").forEach(content::add);
        List<Long> ids = content.stream().map(e -> e.get("id").asLong()).toList();
        assertThat(content).extracting(e -> e.get("status").asText()).containsOnly("PUBLISHED");
        assertThat(ids).contains(published).doesNotContain(draft);

        // DRAFT: 404 for anonymous and for another organizer, visible to the owner and to ADMIN
        call(get("/api/events/" + draft), null, null).andExpect(status().isNotFound());
        call(get("/api/events/" + draft), orgB, null).andExpect(status().isNotFound());
        call(get("/api/events/" + draft), orgA, null).andExpect(status().isOk());
        call(get("/api/events/" + draft), admin, null).andExpect(status().isOk());
        call(get("/api/events/" + published), null, null).andExpect(status().isOk());

        // "mine" has all statuses, only own events
        call(get("/api/events/mine"), orgA, null).andExpect(jsonPath("$.page.totalElements").value(2));
        call(get("/api/events/mine"), orgB, null).andExpect(jsonPath("$.page.totalElements").value(0));
        call(get("/api/events/mine"), null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyOwnerOrAdminCanEditAndTypeCannotChange() throws Exception {
        long id = createEvent(orgA);
        Map<String, Object> changed = concert();
        changed.put("title", "Nuovo titolo");

        call(put("/api/events/" + id), orgB, changed).andExpect(status().isForbidden());
        call(put("/api/events/" + id), orgA, changed)
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Nuovo titolo"));
        changed.put("title", "Titolo admin");
        call(put("/api/events/" + id), admin, changed)
                .andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Titolo admin"));

        changed.put("type", "CONFERENCE");
        call(put("/api/events/" + id), orgA, changed).andExpect(status().isBadRequest());
    }

    @Test
    void publishAndCancelFollowTheStateMachine() throws Exception {
        long id = createEvent(orgA);
        call(post("/api/events/" + id + "/cancel"), orgA, null).andExpect(status().isConflict()); // DRAFT -> CANCELLED
        call(post("/api/events/" + id + "/publish"), orgB, null).andExpect(status().isForbidden());
        call(post("/api/events/" + id + "/publish"), orgA, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        call(post("/api/events/" + id + "/publish"), orgA, null).andExpect(status().isConflict());
        call(post("/api/events/" + id + "/cancel"), admin, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        call(post("/api/events/" + id + "/cancel"), orgA, null).andExpect(status().isConflict());
        call(post("/api/events/" + id + "/publish"), orgA, null).andExpect(status().isConflict());
        call(get("/api/events/" + id), null, null).andExpect(status().isNotFound()); // CANCELLED is hidden
    }

    @Test
    void onlyDraftEventsCanBeDeleted() throws Exception {
        long draft = createEvent(orgA);
        call(delete("/api/events/" + draft), orgB, null).andExpect(status().isForbidden());
        call(post("/api/events/" + draft + "/ticket-types"), orgA,
                Map.of("name", "Standard", "price", 30, "quantityTotal", 100)).andExpect(status().isCreated());
        call(delete("/api/events/" + draft), orgA, null).andExpect(status().isNoContent());
        call(get("/api/events/" + draft), orgA, null).andExpect(status().isNotFound());

        long published = createEvent(orgA);
        call(post("/api/events/" + published + "/publish"), orgA, null).andExpect(status().isOk());
        call(delete("/api/events/" + published), admin, null).andExpect(status().isConflict());
    }

    @Test
    void ticketTypeRules() throws Exception {
        long eventId = createEvent(orgA);
        String url = "/api/events/" + eventId + "/ticket-types";

        call(post(url), orgB, Map.of("name", "VIP", "price", 100, "quantityTotal", 10)).andExpect(status().isForbidden());
        call(post(url), orgA, Map.of("name", "VIP", "price", -1, "quantityTotal", 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.price").exists())
                .andExpect(jsonPath("$.details.quantityTotal").exists());
        long ttId = id(call(post(url), orgA, Map.of("name", "VIP", "price", 100, "quantityTotal", 10))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantitySold").value(0)));
        call(post(url), orgA, Map.of("name", "VIP", "price", 50, "quantityTotal", 5)).andExpect(status().isConflict());

        call(get("/api/events/" + eventId), orgA, null)
                .andExpect(jsonPath("$.ticketTypes[0].id").value(ttId))
                .andExpect(jsonPath("$.ticketTypes[0].name").value("VIP"));

        // Simulate 5 tickets sold (orders come in a later phase).
        TicketType tt = ticketTypes.findById(ttId).orElseThrow();
        tt.setQuantitySold(5);
        ticketTypes.saveAndFlush(tt);

        call(put("/api/ticket-types/" + ttId), orgA, Map.of("name", "VIP", "price", 120, "quantityTotal", 4))
                .andExpect(status().isConflict());
        call(put("/api/ticket-types/" + ttId), orgB, Map.of("name", "VIP", "price", 120, "quantityTotal", 20))
                .andExpect(status().isForbidden());
        call(put("/api/ticket-types/" + ttId), admin, Map.of("name", "VIP", "price", 120, "quantityTotal", 5))
                .andExpect(status().isOk()).andExpect(jsonPath("$.quantityTotal").value(5));
        call(delete("/api/ticket-types/" + ttId), orgA, null).andExpect(status().isConflict());

        long free = id(call(post(url), orgA, Map.of("name", "Standard", "price", 0, "quantityTotal", 1))
                .andExpect(status().isCreated()));
        call(delete("/api/ticket-types/" + free), orgA, null).andExpect(status().isNoContent());
        call(get("/api/events/" + eventId), orgA, null).andExpect(jsonPath("$.ticketTypes.length()").value(1));
    }

    @Test
    void ticketTypesOfACancelledEventCannotBeAddedOrChanged() throws Exception {
        long eventId = createEvent(orgA);
        String url = "/api/events/" + eventId + "/ticket-types";
        call(post("/api/events/" + eventId + "/publish"), orgA, null).andExpect(status().isOk());
        // PUBLISHED: still fine
        long ttId = id(call(post(url), orgA, Map.of("name", "VIP", "price", 100, "quantityTotal", 10))
                .andExpect(status().isCreated()));
        call(put("/api/ticket-types/" + ttId), orgA, Map.of("name", "VIP", "price", 90, "quantityTotal", 12))
                .andExpect(status().isOk());

        call(post("/api/events/" + eventId + "/cancel"), orgA, null).andExpect(status().isOk());
        call(post(url), orgA, Map.of("name", "Late", "price", 10, "quantityTotal", 5))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Cannot add ticket types to a cancelled event"));
        call(put("/api/ticket-types/" + ttId), admin, Map.of("name", "VIP", "price", 1, "quantityTotal", 12))
                .andExpect(status().isConflict());
        call(delete("/api/ticket-types/" + ttId), orgA, null).andExpect(status().isNoContent()); // delete stays allowed
    }

    @Test
    void restPageSizeIsCappedAt50AndDefaultIs20() throws Exception {
        call(get("/api/events?size=1000"), null, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.page.size").value(50));
        call(get("/api/events"), null, null).andExpect(jsonPath("$.page.size").value(20));
    }

    @Test
    void categoryAndVenueRules() throws Exception {
        call(get("/api/categories"), null, null).andExpect(status().isOk());
        call(get("/api/venues/" + venueId), null, null).andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Arena"));
        call(post("/api/categories"), orgA, Map.of("name", "Nope")).andExpect(status().isForbidden());
        // Body must be valid: @Valid runs before @PreAuthorize, so an invalid body would give 400 first.
        call(post("/api/venues"), user, Map.of("name", "X", "address", "Via 1", "city", "Roma", "country", "Italia"))
                .andExpect(status().isForbidden());
        call(post("/api/venues"), orgA, Map.of("name", "X", "address", "Via 1", "city", "Roma", "country", "Italia",
                "latitude", 91, "capacity", 0))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.latitude").exists())
                .andExpect(jsonPath("$.details.capacity").exists());

        createEvent(orgA);
        call(delete("/api/categories/" + categoryId), admin, null).andExpect(status().isConflict());
        call(delete("/api/venues/" + venueId), orgA, null).andExpect(status().isForbidden());
        call(delete("/api/venues/" + venueId), admin, null).andExpect(status().isConflict());

        long unused = id(call(post("/api/categories"), admin, Map.of("name", "Unused-" + System.nanoTime())));
        call(delete("/api/categories/" + unused), admin, null).andExpect(status().isNoContent());
    }
}
