package it.eventhub.event;

import it.eventhub.domain.Concert;
import it.eventhub.domain.Conference;
import it.eventhub.domain.Event;
import it.eventhub.domain.TicketType;
import it.eventhub.event.EventDtos.EventSearch;
import it.eventhub.event.EventDtos.EventType;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;

/**
 * Technique A: Spring Data Specification (JPA Criteria API). Each optional filter is one small predicate;
 * only the filters present in the request are added, then joined with AND. Values always go in as bind
 * parameters, never concatenated into the query, so the user cannot inject SQL.
 */
final class EventSpecs {

    private EventSpecs() {
    }

    /** Public search: always PUBLISHED, plus every filter the client sent. */
    static Specification<Event> publicSearch(EventSearch s) {
        List<Specification<Event>> specs = new ArrayList<>();
        specs.add((root, query, cb) -> cb.equal(root.get("status"), Event.Status.PUBLISHED));
        if (s.q() != null && !s.q().isBlank()) {
            String pattern = "%" + s.q().trim().toLowerCase() + "%";
            specs.add((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("title")), pattern),
                    cb.like(cb.lower(root.get("description")), pattern)));
        }
        if (s.city() != null && !s.city().isBlank()) {
            specs.add((root, query, cb) ->
                    cb.equal(cb.lower(root.get("venue").get("city")), s.city().trim().toLowerCase()));
        }
        if (s.categoryId() != null) {
            specs.add((root, query, cb) -> cb.equal(root.get("category").get("id"), s.categoryId()));
        }
        if (s.type() != null) {
            // JOINED inheritance: root.type() is the subclass, read from the dtype column.
            Class<? extends Event> type = s.type() == EventType.CONCERT ? Concert.class : Conference.class;
            specs.add((root, query, cb) -> cb.equal(root.type(), type));
        }
        if (s.minPrice() != null) {
            specs.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("basePrice"), s.minPrice()));
        }
        if (s.maxPrice() != null) {
            specs.add((root, query, cb) -> cb.lessThanOrEqualTo(root.get("basePrice"), s.maxPrice()));
        }
        if (s.from() != null) {
            specs.add((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("startAt"), s.from()));
        }
        if (s.to() != null) {
            specs.add((root, query, cb) -> cb.lessThanOrEqualTo(root.get("startAt"), s.to()));
        }
        if (s.organizerId() != null) {
            specs.add((root, query, cb) -> cb.equal(root.get("organizer").get("id"), s.organizerId()));
        }
        if (Boolean.TRUE.equals(s.onlyAvailable())) {
            // EXISTS (select 1 from ticket_types tt where tt.event_id = e.id and tt.quantity_sold < tt.quantity_total)
            specs.add((root, query, cb) -> {
                Subquery<Long> free = query.subquery(Long.class);
                var tt = free.from(TicketType.class);
                free.select(tt.get("id")).where(
                        cb.equal(tt.get("event"), root),
                        cb.lessThan(tt.get("quantitySold"), tt.get("quantityTotal")));
                return cb.exists(free);
            });
        }
        return Specification.allOf(specs);
    }
}
