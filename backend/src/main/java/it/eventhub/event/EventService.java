package it.eventhub.event;

import it.eventhub.auth.UserService;
import it.eventhub.category.CategoryService;
import it.eventhub.domain.Concert;
import it.eventhub.domain.Conference;
import it.eventhub.domain.Event;
import it.eventhub.domain.EventRepository;
import it.eventhub.domain.ReviewRepository;
import it.eventhub.domain.ReviewRepository.RatingStats;
import it.eventhub.domain.TicketType;
import it.eventhub.domain.TicketTypeRepository;
import it.eventhub.event.EventDtos.EventDto;
import it.eventhub.event.EventDtos.EventRequest;
import it.eventhub.event.EventDtos.EventType;
import it.eventhub.event.EventDtos.TicketTypeDto;
import it.eventhub.event.EventDtos.TicketTypeRequest;
import it.eventhub.venue.VenueService;
import lombok.RequiredArgsConstructor;
import org.hibernate.Hibernate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class EventService {

    private final EventRepository events;
    private final TicketTypeRepository ticketTypes;
    private final ReviewRepository reviews;
    private final UserService userService;
    private final VenueService venueService;
    private final CategoryService categoryService;

    // ---------- read ----------

    @Transactional(readOnly = true)
    public Page<EventDto> listPublished(Pageable pageable) {
        return withRatings(events.findByStatus(Event.Status.PUBLISHED, pageable));
    }

    @Transactional(readOnly = true)
    public Page<EventDto> listMine(String email, Pageable pageable) {
        return withRatings(events.findByOrganizerEmail(email, pageable));
    }

    /** PUBLISHED: everyone. DRAFT/CANCELLED: only owner or ADMIN, others get 404 (they must not know it exists). */
    @Transactional(readOnly = true)
    public EventDto get(Long id, Authentication auth) {
        Event e = getById(id);
        if (e.getStatus() != Event.Status.PUBLISHED && !isOwnerOrAdmin(e, auth)) {
            throw notFound();
        }
        return withRatings(e);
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
        if (req.quantityTotal() < t.getQuantitySold()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "quantityTotal cannot be lower than the " + t.getQuantitySold() + " tickets already sold");
        }
        requireUniqueName(t.getEvent(), req.name(), t);
        copy(req, t);
        return TicketTypeDto.from(t);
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

    /** Ratings of a whole page with ONE grouped query (not one query per event). */
    private Page<EventDto> withRatings(Page<Event> page) {
        List<Long> ids = page.getContent().stream().map(Event::getId).toList();
        Map<Long, RatingStats> stats = ids.isEmpty() ? Map.of() : reviews.ratingStats(ids).stream()
                .collect(Collectors.toMap(RatingStats::getEventId, Function.identity()));
        return page.map(e -> EventDto.from(e, stats.get(e.getId())));
    }

    private EventDto withRatings(Event e) {
        return EventDto.from(e, reviews.ratingStats(List.of(e.getId())).stream().findFirst().orElse(null));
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
