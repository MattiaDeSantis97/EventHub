package it.eventhub.order;

import com.fasterxml.jackson.databind.JsonNode;
import it.eventhub.ApiTestSupport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderFlowTest extends ApiTestSupport {

    @Test
    void buyTicketsComputesTotalCreatesTicketsAndUpdatesStock() throws Exception {
        long eventId = event("EUR", true);
        long vip = ticketType(eventId, "VIP", 100, 10);
        long std = ticketType(eventId, "Standard", 30.50, 100);

        JsonNode order = body(call(post("/api/orders"), buyer, Map.of("items", List.of(
                Map.of("ticketTypeId", vip, "quantity", 2),
                Map.of("ticketTypeId", std, "quantity", 3))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.total").value(291.5))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.tickets.length()").value(5))
                .andExpect(jsonPath("$.tickets[0].holderName").value("Test buyer"))
                .andExpect(jsonPath("$.tickets[0].eventId").value(eventId)));
        Set<String> codes = new HashSet<>();
        order.get("tickets").forEach(t -> codes.add(t.get("code").asText()));
        assertThat(codes).hasSize(5);
        long orderId = order.get("id").asLong();

        call(get("/api/events/" + eventId), null, null)
                .andExpect(jsonPath("$.ticketTypes[0].quantitySold").value(2))
                .andExpect(jsonPath("$.ticketTypes[1].quantitySold").value(3));
        call(get("/api/orders/mine"), buyer, null).andExpect(jsonPath("$.page.totalElements").value(1));
        call(get("/api/tickets/mine"), buyer, null)
                .andExpect(jsonPath("$.page.totalElements").value(5))
                .andExpect(jsonPath("$.content[0].eventTitle").value("Vasco Live"));

        // Only the buyer and ADMIN see the order; for anyone else it does not exist.
        call(get("/api/orders/" + orderId), buyer, null).andExpect(status().isOk());
        call(get("/api/orders/" + orderId), admin, null).andExpect(status().isOk());
        call(get("/api/orders/" + orderId), other, null).andExpect(status().isNotFound());
        call(get("/api/orders/" + orderId), null, null).andExpect(status().isUnauthorized());
    }

    @Test
    void soldOutIs409AndQuantityIsValidated() throws Exception {
        long tt = ticketType(event("EUR", true), "Standard", 20, 2);

        call(post("/api/orders"), buyer, order(tt, 3)).andExpect(status().isConflict());
        call(post("/api/orders"), buyer, order(tt, 2)).andExpect(status().isCreated());
        call(post("/api/orders"), other, order(tt, 1)).andExpect(status().isConflict());

        call(post("/api/orders"), buyer, order(tt, 11)).andExpect(status().isBadRequest());
        call(post("/api/orders"), buyer, order(tt, 0)).andExpect(status().isBadRequest());
        call(post("/api/orders"), buyer, Map.of("items", List.of())).andExpect(status().isBadRequest());
    }

    @Test
    void draftOrStartedEventIs409() throws Exception {
        long draftType = ticketType(event("EUR", false), "Standard", 20, 10);
        call(post("/api/orders"), buyer, order(draftType, 1)).andExpect(status().isConflict());

        long started = event("EUR", true);
        long startedType = ticketType(started, "Standard", 20, 10);
        moveEvent(started, Instant.now().minus(1, ChronoUnit.HOURS), Instant.now().plus(2, ChronoUnit.HOURS));
        call(post("/api/orders"), buyer, order(startedType, 1)).andExpect(status().isConflict());
    }

    @Test
    void mixedCurrenciesAre400() throws Exception {
        long eur = ticketType(event("EUR", true), "Standard", 20, 10);
        long usd = ticketType(event("USD", true), "Standard", 20, 10);
        call(post("/api/orders"), buyer, Map.of("items", List.of(
                Map.of("ticketTypeId", eur, "quantity", 1),
                Map.of("ticketTypeId", usd, "quantity", 1))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void cancelReleasesTicketsAndOnlyOnce() throws Exception {
        long eventId = event("EUR", true);
        long tt = ticketType(eventId, "Standard", 20, 10);
        long orderId = id(call(post("/api/orders"), buyer, order(tt, 2)).andExpect(status().isCreated()));

        call(post("/api/orders/" + orderId + "/cancel"), other, null).andExpect(status().isNotFound());
        call(post("/api/orders/" + orderId + "/cancel"), buyer, null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        call(get("/api/events/" + eventId), null, null).andExpect(jsonPath("$.ticketTypes[0].quantitySold").value(0));
        call(post("/api/orders/" + orderId + "/cancel"), buyer, null).andExpect(status().isConflict());
    }

    @Test
    void cancelLessThan24hBeforeTheEventIs409() throws Exception {
        long eventId = event("EUR", true);
        long orderId = id(call(post("/api/orders"), buyer, order(ticketType(eventId, "Standard", 20, 10), 1))
                .andExpect(status().isCreated()));
        moveEvent(eventId, Instant.now().plus(2, ChronoUnit.HOURS), Instant.now().plus(5, ChronoUnit.HOURS));
        call(post("/api/orders/" + orderId + "/cancel"), buyer, null).andExpect(status().isConflict());
    }

    @Test
    void organizerSeesOrdersAndSalesOfOwnEventOnly() throws Exception {
        long eventId = event("EUR", true);
        long tt = ticketType(eventId, "Standard", 25, 10);
        call(post("/api/orders"), buyer, order(tt, 3)).andExpect(status().isCreated());
        long cancelled = id(call(post("/api/orders"), other, order(tt, 1)).andExpect(status().isCreated()));
        call(post("/api/orders/" + cancelled + "/cancel"), other, null).andExpect(status().isOk());

        call(get("/api/events/" + eventId + "/orders"), orgA, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2));
        call(get("/api/events/" + eventId + "/sales"), orgA, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketsSold").value(3)) // the cancelled order does not count
                .andExpect(jsonPath("$.revenue").value(75.0))
                .andExpect(jsonPath("$.currency").value("EUR"));
        call(get("/api/events/" + eventId + "/sales"), admin, null).andExpect(status().isOk());

        call(get("/api/events/" + eventId + "/orders"), orgB, null).andExpect(status().isForbidden());
        call(get("/api/events/" + eventId + "/sales"), orgB, null).andExpect(status().isForbidden());
        call(get("/api/events/" + eventId + "/sales"), buyer, null).andExpect(status().isForbidden());
    }
}
