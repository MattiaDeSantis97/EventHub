package it.eventhub.graphql;

import it.eventhub.domain.Event;
import it.eventhub.domain.ReviewRepository.RatingStats;
import it.eventhub.event.EventDtos;
import it.eventhub.event.EventDtos.EventSearch;
import it.eventhub.event.EventDtos.EventType;
import it.eventhub.event.EventDtos.TicketTypeDto;
import it.eventhub.event.EventService;
import it.eventhub.order.OrderDtos.OrderDto;
import it.eventhub.order.OrderService;
import it.eventhub.review.ReviewDtos.ReviewDto;
import it.eventhub.review.ReviewDtos.ReviewRequest;
import it.eventhub.review.ReviewService;
import it.eventhub.stats.CategoryStatsDto;
import it.eventhub.stats.StatsDtos.OrganizerStatsDto;
import it.eventhub.stats.StatsService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.Arguments;
import org.springframework.graphql.data.method.annotation.BatchMapping;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * GraphQL entry point (schema: resources/graphql/schema.graphqls). Only calls the existing services:
 * no business rule or query lives here.
 * Security: POST /graphql is open at HTTP level, every protected field has its own @PreAuthorize.
 * Event fields that need the DB (ticketTypes, reviews, averageRating, reviewCount) are @BatchMapping:
 * they run only if the client asks for them, and once for ALL the events of the response (no N+1).
 */
@Controller
@RequiredArgsConstructor
public class GraphQlController {

    static final int MAX_PAGE_SIZE = 50;

    private final EventService eventService;
    private final ReviewService reviewService;
    private final OrderService orderService;
    private final StatsService statsService;

    /** GraphQL enum -> entity property; the same names EventService accepts for sorting. */
    public enum EventSort {
        START_AT("startAt"), BASE_PRICE("basePrice"), TITLE("title");

        final String property;

        EventSort(String property) {
            this.property = property;
        }
    }

    /** Shape of EventPage and OrderPage. */
    public record PageDto<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

        static <T> PageDto<T> of(Page<T> p) {
            return new PageDto<>(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
        }
    }

    // ---------- queries ----------

    @QueryMapping
    public PageDto<Event> events(@Argument EventSearch filter, @Argument int page, @Argument int size,
                                 @Argument EventSort sortBy, @Argument Sort.Direction direction) {
        EventSearch search = filter != null ? filter : new EventSearch(null, null, null, null, null, null, null, null,
                null, null);
        Pageable pageable = pageRequest(page, size, Sort.by(direction, sortBy.property));
        return PageDto.of(eventService.searchEntities(search, pageable));
    }

    @QueryMapping
    public Event event(@Argument Long id, Authentication auth) {
        return eventService.getVisible(id, auth);
    }

    @QueryMapping
    public List<CategoryStatsDto> categoryStats() {
        return statsService.categories();
    }

    @QueryMapping
    @PreAuthorize("isAuthenticated()")
    public PageDto<OrderDto> myOrders(@Argument int page, @Argument int size, Authentication auth) {
        return PageDto.of(orderService.listMine(auth.getName(),
                pageRequest(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))));
    }

    @QueryMapping
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public OrganizerStatsDto organizerStats(Authentication auth) {
        return statsService.organizerStats(null, auth);
    }

    // ---------- mutation ----------

    /** @Arguments binds rating and comment into the REST body record, so the same @Min/@Max/@Size apply. */
    @MutationMapping
    @PreAuthorize("isAuthenticated()")
    public ReviewDto createReview(@Argument Long eventId, @Arguments @Valid ReviewRequest review, Authentication auth) {
        return reviewService.create(eventId, review, auth.getName());
    }

    // ---------- Event fields ("Event" is an interface: each mapping applies to Concert and Conference) ----------

    @SchemaMapping(typeName = "Event")
    public EventType type(Event event) {
        return EventDtos.typeOf(event);
    }

    @BatchMapping
    public Map<Event, List<TicketTypeDto>> ticketTypes(List<Event> events) {
        Map<Long, List<TicketTypeDto>> byId = eventService.ticketTypesByEvent(ids(events));
        return byEvent(events, e -> byId.getOrDefault(e.getId(), List.of()));
    }

    @BatchMapping
    public Map<Event, List<ReviewDto>> reviews(List<Event> events) {
        Map<Long, List<ReviewDto>> byId = reviewService.listForEvents(ids(events));
        return byEvent(events, e -> byId.getOrDefault(e.getId(), List.of()));
    }

    /** Missing key = null in the response (no reviews yet). Rounded to 1 decimal like the REST EventDto. */
    @BatchMapping
    public Map<Event, Double> averageRating(List<Event> events) {
        Map<Long, RatingStats> stats = eventService.ratings(events);
        Map<Event, Double> result = new HashMap<>();
        for (Event e : events) {
            RatingStats s = stats.get(e.getId());
            if (s != null) {
                result.put(e, Math.round(s.getAverage() * 10) / 10.0);
            }
        }
        return result;
    }

    @BatchMapping
    public Map<Event, Integer> reviewCount(List<Event> events) {
        Map<Long, RatingStats> stats = eventService.ratings(events);
        return byEvent(events, e -> stats.containsKey(e.getId()) ? (int) stats.get(e.getId()).getCount() : 0);
    }

    // ---------- helpers ----------

    /** Page size capped at MAX_PAGE_SIZE: a client cannot ask for the whole table in one call. */
    private static Pageable pageRequest(int page, int size, Sort sort) {
        return PageRequest.of(Math.max(page, 0), Math.max(1, Math.min(size, MAX_PAGE_SIZE)), sort);
    }

    private static List<Long> ids(List<Event> events) {
        return events.stream().map(Event::getId).toList();
    }

    private static <V> Map<Event, V> byEvent(List<Event> events, Function<Event, V> value) {
        return events.stream().collect(Collectors.toMap(Function.identity(), value));
    }
}
