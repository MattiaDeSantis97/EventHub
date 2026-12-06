package it.eventhub.review;

import it.eventhub.ApiTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ReviewFlowTest extends ApiTestSupport {

    long eventId;
    String url;

    /** buyer has a PAID ticket; the event is still in the future. */
    @BeforeEach
    void buyTicket() throws Exception {
        eventId = event("EUR", true);
        url = "/api/events/" + eventId + "/reviews";
        call(post("/api/orders"), buyer, order(ticketType(eventId, "Standard", 20, 10), 1))
                .andExpect(status().isCreated());
    }

    void endEvent() {
        moveEvent(eventId, Instant.now().minus(2, ChronoUnit.DAYS), Instant.now().minus(1, ChronoUnit.DAYS));
    }

    @Test
    void cannotReviewBeforeTheEnd() throws Exception {
        call(post(url), buyer, Map.of("rating", 5)).andExpect(status().isConflict());
    }

    @Test
    void onlyAttendeesCanReviewAndOnlyOnce() throws Exception {
        endEvent();
        call(post(url), other, Map.of("rating", 5)).andExpect(status().isForbidden());
        call(post(url), null, Map.of("rating", 5)).andExpect(status().isUnauthorized());

        call(post(url), buyer, Map.of("rating", 4, "comment", "Bello"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating").value(4));
        call(post(url), buyer, Map.of("rating", 3)).andExpect(status().isConflict());
    }

    @Test
    void ratingAndCommentAreValidated() throws Exception {
        endEvent();
        call(post(url), buyer, Map.of("rating", 6)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.rating").exists());
        call(post(url), buyer, Map.of("rating", 0)).andExpect(status().isBadRequest());
        call(post(url), buyer, Map.of("rating", 3, "comment", "x".repeat(1001))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.comment").exists());
    }

    @Test
    void onlyAuthorOrAdminCanEditOrDelete() throws Exception {
        endEvent();
        long reviewId = id(call(post(url), buyer, Map.of("rating", 2)).andExpect(status().isCreated()));

        call(put("/api/reviews/" + reviewId), other, Map.of("rating", 1)).andExpect(status().isForbidden());
        call(delete("/api/reviews/" + reviewId), other, null).andExpect(status().isForbidden());
        call(put("/api/reviews/" + reviewId), buyer, Map.of("rating", 5, "comment", "Ripensandoci, ottimo"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rating").value(5));
        call(delete("/api/reviews/" + reviewId), admin, null).andExpect(status().isNoContent());
        call(get(url), null, null).andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    void publicListShowsFirstNameAndInitialOnlyAndEventHasRating() throws Exception {
        endEvent();
        call(post(url), buyer, Map.of("rating", 4, "comment", "Bello")).andExpect(status().isCreated());

        // TestUsers: firstName "Test", lastName = part of the email before '@' ("buyer").
        call(get(url), null, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].reviewer").value("Test b."))
                .andExpect(jsonPath("$.content[0].email").doesNotExist())
                .andExpect(jsonPath("$.content[0].userId").doesNotExist());
        call(get("/api/events/" + eventId), null, null)
                .andExpect(jsonPath("$.averageRating").value(4.0))
                .andExpect(jsonPath("$.reviewCount").value(1));
    }
}
