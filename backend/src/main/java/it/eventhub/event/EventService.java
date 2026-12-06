package it.eventhub.event;

import it.eventhub.auth.UserService;
import it.eventhub.category.CategoryService;
import it.eventhub.domain.Concert;
import it.eventhub.domain.Conference;
import it.eventhub.domain.Event;
import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Order;
import it.eventhub.domain.ReviewRepository;
import it.eventhub.domain.ReviewRepository.RatingStats;
import it.eventhub.domain.TicketType;
import it.eventhub.domain.TicketTypeRepository;
import it.eventhub.domain.Venue;
import it.eventhub.event.EventDtos.EventDto;
import it.eventhub.event.EventDtos.EventRequest;
import it.eventhub.event.EventDtos.EventSearch;
import it.eventhub.event.EventDtos.EventType;
import it.eventhub.event.EventDtos.TicketTypeDto;
import it.eventhub.event.EventDtos.TicketTypeRequest;
import it.eventhub.event.EventDtos.WeatherDto;
import it.eventhub.external.ExternalServiceException;
import it.eventhub.external.FrankfurterClient;
import it.eventhub.external.FrankfurterClient.ExchangeRate;
import it.eventhub.external.OpenMeteoClient;
import it.eventhub.venue.VenueService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Hibernate;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventService {

    static final Set<String> SORTABLE = Set.of("startAt", "basePrice", "title", "createdAt");
    static final int RECOMMENDATIONS = 10;

    private final EventRepository events;
    private final TicketTypeRepository ticketTypes;
    private final ReviewRepository reviews;
    private final UserService userService;
    private final VenueService venueService;
    private final CategoryService categoryService;
    private final OpenMeteoClient openMeteo;
    private final FrankfurterClient frankfurter;

    // ---------- read ----------

    /** Public search: filters in EventSpecs (always PUBLISHED), sort checked against SORTABLE. */
    @Transactional(readOnly = true)
    public Page<EventDto> search(EventSearch search, Pageable pageable, String currency) {
        requireCurrencyCode(currency);
        return withRatings(searchEntities(search, pageable), currency);
    }

    /** Same search as the REST list, but returns the entities: GraphQL resolves the other fields on demand. */
    @Transactional(readOnly = true)
    public Page<Event> searchEntities(EventSearch search, Pageable pageable) {
        requireSortable(pageable);
        return events.findAll(EventSpecs.publicSearch(search), pageable);
    }

    /** Ticket types of many events with ONE query, grouped by event id (GraphQL batch loading). */
    @Transactional(readOnly = true)
    public Map<Long, List<TicketTypeDto>> ticketTypesByEvent(Collection<Long> eventIds) {
        return ticketTypes.findByEventIdInOrderById(eventIds).stream()
                .collect(Collectors.groupingBy(t -> t.getEvent().getId(),
                        Collectors.mapping(TicketTypeDto::from, Collectors.toList())));
    }

    @Transactional(readOnly = true)
    public Page<EventDto> listMine(String email, Pageable pageable) {
        requireSortable(pageable);
        return withRatings(events.findByOrganizerEmail(email, pageable));
    }

    /** Up to 10 upcoming events in the categories the user already bought, without the events already bought. */
    @Transactional(readOnly = true)
    public List<EventDto> recommendations(String email) {
        List<Event> list = events.recommendedFor(email, Event.Status.PUBLISHED, Order.Status.PAID, Instant.now(),
                Limit.of(RECOMMENDATIONS));
        Map<Long, RatingStats> stats = ratings(list);
        return list.stream().map(e -> EventDto.from((Event) Hibernate.unproxy(e), stats.get(e.getId()), null)).toList();
    }

    /** Visibility in getVisible. With ?currency=XXX prices are also converted. */
    @Transactional(readOnly = true)
    public EventDto get(Long id, Authentication auth, String currency) {
        requireCurrencyCode(currency);
        return withRatings(getVisible(id, auth), currency);
    }

    /**
     * Forecast for the event day at the venue. Same visibility as the event detail.
     * "Not possible" cases (no coordinates, date outside the forecast window) are a normal 200 answer;
     * Open-Meteo down is 503, because the forecast is the only thing this endpoint returns.
     */
    @Transactional(readOnly = true)
    public WeatherDto weather(Long id, Authentication auth) {
        Event e = getVisible(id, auth);
        Venue v = e.getVenue();
        if (v.getLatitude() == null || v.getLongitude() == null) {
            return WeatherDto.unavailable("Venue has no coordinates");
        }
        LocalDate date = LocalDate.ofInstant(e.getStartAt(), ZoneOffset.UTC);
        if (!openMeteo.isInForecastWindow(date)) {
            return WeatherDto.unavailable("Forecast not available for this date");
        }
        return WeatherDto.from(openMeteo.forecast(v.getLatitude(), v.getLongitude(), date));
    }

    // ---------- write ----------

    @Transactional
    public EventDto create(EventRequest req, String email) {
        Event e = req.type() == EventType.CONCERT ? new Concert() : new Conference();
        e.setOrganizer(userService.getByEmail(email));
        e.setStatus(Event.Status.DRAFT);
        copy(req, e);
        return EventDto.from(events.save(e));
    }

    @Transactional
    public EventDto update(Long id, EventRequest req, Authentication auth) {
        Event e = getById(id);
        requireOwnerOrAdmin(e, auth);
        // The type is the subclass (a row in "concerts" or "conferences"): changing it would mean a new event.
        if (req.type() != EventDtos.typeOf(e)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Event type cannot be changed");
        }
        copy(req, e);
        return withRatings(e);
    }

    @Transactional
    public EventDto publish(Long id, Authentication auth) {
        return changeStatus(id, auth, Event.Status.DRAFT, Event.Status.PUBLISHED);
    }

    @Transactional
    public EventDto cancel(Long id, Authentication auth) {
        return changeStatus(id, auth, Event.Status.PUBLISHED, Event.Status.CANCELLED);
    }

    /** Only DRAFT events can be deleted: a published one may already have buyers. */
    @Transactional
    public void delete(Long id, Authentication auth) {
        Event e = getById(id);
        requireOwnerOrAdmin(e, auth);
        if (e.getStatus() != Event.Status.DRAFT) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only DRAFT events can be deleted");
        }
        events.delete(e); // ticket types go too (cascade REMOVE on Event.ticketTypes)
    }

    // ---------- ticket types ----------

    @Transactional
    public TicketTypeDto createTicketType(Long eventId, TicketTypeRequest req, Authentication auth) {
        Event e = getById(eventId);
        requireOwnerOrAdmin(e, auth);
        requireNotCancelled(e, "Cannot add ticket types to a cancelled event");
        requireUniqueName(e, req.name(), null);
        TicketType t = new TicketType();
        t.setEvent(e);
        copy(req, t);
        e.getTicketTypes().add(t); // keep both sides of the relation in sync in memory
        return TicketTypeDto.from(ticketTypes.save(t));
    }

    @Transactional
    public TicketTypeDto updateTicketType(Long id, TicketTypeRequest req, Authentication auth) {
        TicketType t = getTicketType(id);
        requireOwnerOrAdmin(t.getEvent(), auth);
        requireNotCancelled(t.getEvent(), "Cannot change ticket types of a cancelled event");
        if (req.quantityTotal() < t.getQuantitySold()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "quantityTotal cannot be lower than the " + t.getQuantitySold() + " tickets already sold");
        }
        requireUniqueName(t.getEvent(), req.name(), t);
        copy(req, t);
        return TicketTypeDto.from(t);
    }

    /** A cancelled event sells nothing: no new ticket types, no price or quantity changes. Delete stays allowed. */
    private static void requireNotCancelled(Event e, String message) {
        if (e.getStatus() == Event.Status.CANCELLED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, message);
        }
    }

    @Transactional
    public void deleteTicketType(Long id, Authentication auth) {
        TicketType t = getTicketType(id);
        requireOwnerOrAdmin(t.getEvent(), auth);
        if (t.getQuantitySold() > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Tickets of this type were already sold");
        }
        t.getEvent().getTicketTypes().remove(t);
        ticketTypes.delete(t);
    }

    // ---------- ownership: the ONE place that decides who can manage an event ----------

    /** Throws 403 unless the current user organizes this event or is ADMIN. */
    public void requireOwnerOrAdmin(Event e, Authentication auth) {
        if (!isOwnerOrAdmin(e, auth)) {
            throw new AccessDeniedException("Only the event organizer or an ADMIN can do this");
        }
    }

    private static boolean isOwnerOrAdmin(Event e, Authentication auth) {
        if (auth == null) { // anonymous request on a public endpoint
            return false;
        }
        return isAdmin(auth) || e.getOrganizer().getEmail().equals(auth.getName());
    }

    /** Also used by orders and reviews for their "owner or ADMIN" checks. */
    public static boolean isAdmin(Authentication auth) {
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }

    // ---------- helpers ----------

    /**
     * Whitelist of sortable properties. The client chooses only among these names: anything else is 400,
     * so a request can never sort on (or probe) other fields like organizer.passwordHash.
     */
    private static void requireSortable(Pageable pageable) {
        for (Sort.Order o : pageable.getSort()) {
            if (!SORTABLE.contains(o.getProperty())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Cannot sort by '" + o.getProperty() + "'. Allowed: " + SORTABLE);
            }
        }
    }

    private Page<EventDto> withRatings(Page<Event> page) {
        return withRatings(page, null);
    }

    /** Ratings of a whole page with ONE grouped query (not one query per event); prices converted if asked. */
    private Page<EventDto> withRatings(Page<Event> page, String currency) {
        Map<Long, RatingStats> stats = ratings(page.getContent());
        Map<String, ExchangeRate> rates = rates(page.getContent(), currency);
        return page.map(e -> EventDto.from(e, stats.get(e.getId()), rates.get(e.getCurrency())));
    }

    /** Average rating and count per event id, ONE grouped query for the whole list. */
    public Map<Long, RatingStats> ratings(List<Event> list) {
        List<Long> ids = list.stream().map(Event::getId).toList();
        return ids.isEmpty() ? Map.of() : reviews.ratingStats(ids).stream()
                .collect(Collectors.toMap(RatingStats::getEventId, Function.identity()));
    }

    private EventDto withRatings(Event e) {
        return withRatings(e, null);
    }

    private EventDto withRatings(Event e, String currency) {
        return EventDto.from(e, reviews.ratingStats(List.of(e.getId())).stream().findFirst().orElse(null),
                rates(List.of(e), currency).get(e.getCurrency()));
    }

    // ---------- price conversion (Frankfurter) ----------

    private static void requireCurrencyCode(String currency) {
        if (currency != null && !currency.matches("[A-Z]{3}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "currency must be a 3-letter ISO 4217 code in uppercase, like USD");
        }
    }

    /**
     * One rate per distinct event currency of the page (usually just EUR -> one lookup), not one per event.
     * Empty map = no conversion asked. A null value = service down for that currency.
     */
    private Map<String, ExchangeRate> rates(List<Event> list, String to) {
        Map<String, ExchangeRate> rates = new HashMap<>();
        if (to != null) {
            list.stream().map(Event::getCurrency).distinct().forEach(from -> rates.put(from, rate(from, to)));
        }
        return rates;
    }

    /**
     * Conversion is extra information: if Frankfurter is down the events are still returned, with
     * convertedPrice null. An unsupported currency is the client's mistake instead: 400 (from FrankfurterClient).
     */
    private ExchangeRate rate(String from, String to) {
        if (from.equals(to)) {
            return new ExchangeRate(to, BigDecimal.ONE, LocalDate.now(ZoneOffset.UTC)); // nothing to ask
        }
        try {
            return frankfurter.latest(from, to);
        } catch (ExternalServiceException ex) {
            log.warn("Prices returned without conversion to {}: {}", to, ex.getMessage());
            return null;
        }
    }

    /** State machine: the only allowed moves are DRAFT -> PUBLISHED and PUBLISHED -> CANCELLED. */
    private EventDto changeStatus(Long id, Authentication auth, Event.Status from, Event.Status to) {
        Event e = getById(id);
        requireOwnerOrAdmin(e, auth);
        if (e.getStatus() != from) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Event is " + e.getStatus() + ": only a " + from + " event can become " + to);
        }
        e.setStatus(to);
        return withRatings(e);
    }

    /** Same rule as UNIQUE (event_id, name) in the DB, checked first to give a clear 409. */
    private static void requireUniqueName(Event e, String name, TicketType self) {
        boolean taken = e.getTicketTypes().stream()
                .anyMatch(other -> other != self && other.getName().equalsIgnoreCase(name.trim()));
        if (taken) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This event already has a ticket type named " + name);
        }
    }

    /** PUBLISHED: everyone. DRAFT/CANCELLED: only owner or ADMIN, others get 404 (they must not know it exists). */
    @Transactional(readOnly = true)
    public Event getVisible(Long id, Authentication auth) {
        Event e = getById(id);
        if (e.getStatus() != Event.Status.PUBLISHED && !isOwnerOrAdmin(e, auth)) {
            throw notFound();
        }
        return e;
    }

    private Event getById(Long id) {
        // If a lazy reference (e.g. TicketType.event) already put a proxy of the abstract Event in the session,
        // Hibernate returns that proxy: unproxy it so "instanceof Concert" sees the real subclass.
        return events.findWithDetailsById(id).map(e -> (Event) Hibernate.unproxy(e)).orElseThrow(EventService::notFound);
    }

    private TicketType getTicketType(Long id) {
        return ticketTypes.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticket type not found"));
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found");
    }

    private void copy(EventRequest req, Event e) {
        e.setTitle(req.title().trim());
        e.setDescription(req.description());
        e.setStartAt(req.startAt());
        e.setEndAt(req.endAt());
        e.setBasePrice(req.basePrice());
        e.setCurrency(req.currency() != null ? req.currency() : "EUR");
        e.setVenue(venueService.getById(req.venueId()));          // 404 if missing
        e.setCategory(categoryService.getById(req.categoryId())); // 404 if missing
        if (e instanceof Concert c) {
            c.setArtist(req.artist().trim());
            c.setGenre(req.genre());
        } else if (e instanceof Conference c) {
            c.setSpeakers(req.speakers());
            c.setAgenda(req.agenda());
        }
    }

    private static void copy(TicketTypeRequest req, TicketType t) {
        t.setName(req.name().trim());
        t.setPrice(req.price());
        t.setQuantityTotal(req.quantityTotal());
    }
}
