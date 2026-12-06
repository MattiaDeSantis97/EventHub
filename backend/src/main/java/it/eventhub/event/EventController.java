package it.eventhub.event;

import it.eventhub.event.EventDtos.EventDto;
import it.eventhub.event.EventDtos.EventRequest;
import it.eventhub.event.EventDtos.EventSearch;
import it.eventhub.event.EventDtos.TicketTypeDto;
import it.eventhub.event.EventDtos.TicketTypeRequest;
import it.eventhub.event.EventDtos.WeatherDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Events and their ticket types. "Authentication auth" is the logged-in user (null when anonymous):
 * EventService uses it for the owner-or-ADMIN check.
 * Write endpoints: @PreAuthorize checks the role, EventService.requireOwnerOrAdmin checks the ownership.
 */
@RestController
@RequiredArgsConstructor
public class EventController {

    private static final String ORGANIZER_OR_ADMIN = "hasAnyRole('ORGANIZER', 'ADMIN')";

    private final EventService eventService;

    // Public: only PUBLISHED, soonest first. Optional filters in EventSearch (?q=&city=&categoryId=...).
    // Optional ?currency=USD adds convertedPrice to the event and to each ticket type (Frankfurter rates).
    @GetMapping("/api/events")
    public Page<EventDto> list(EventSearch search,
                               @PageableDefault(size = 20, sort = "startAt", direction = Sort.Direction.ASC) Pageable pageable,
                               @RequestParam(required = false) String currency) {
        return eventService.search(search, pageable, currency);
    }

    // Any logged-in user (SecurityConfig default rule).
    @GetMapping("/api/users/me/recommendations")
    public List<EventDto> recommendations(Authentication auth) {
        return eventService.recommendations(auth.getName());
    }

    @GetMapping("/api/events/mine")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public Page<EventDto> mine(Authentication auth,
                               @PageableDefault(size = 20, sort = "startAt", direction = Sort.Direction.ASC) Pageable pageable) {
        return eventService.listMine(auth.getName(), pageable);
    }

    // Public if PUBLISHED, otherwise 404 unless owner/ADMIN. Optional ?currency= as in the list.
    @GetMapping("/api/events/{id}")
    public EventDto get(@PathVariable Long id, Authentication auth, @RequestParam(required = false) String currency) {
        return eventService.get(id, auth, currency);
    }

    // Same visibility as the detail. Forecast of the event day (Open-Meteo), 503 if the service is down.
    @GetMapping("/api/events/{id}/weather")
    public WeatherDto weather(@PathVariable Long id, Authentication auth) {
        return eventService.weather(id, auth);
    }

    @PostMapping("/api/events")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public EventDto create(@Valid @RequestBody EventRequest req, Authentication auth) {
        return eventService.create(req, auth.getName());
    }

    @PutMapping("/api/events/{id}")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public EventDto update(@PathVariable Long id, @Valid @RequestBody EventRequest req, Authentication auth) {
        return eventService.update(id, req, auth);
    }

    @PostMapping("/api/events/{id}/publish")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public EventDto publish(@PathVariable Long id, Authentication auth) {
        return eventService.publish(id, auth);
    }

    @PostMapping("/api/events/{id}/cancel")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public EventDto cancel(@PathVariable Long id, Authentication auth) {
        return eventService.cancel(id, auth);
    }

    @DeleteMapping("/api/events/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public void delete(@PathVariable Long id, Authentication auth) {
        eventService.delete(id, auth);
    }

    @PostMapping("/api/events/{eventId}/ticket-types")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public TicketTypeDto createTicketType(@PathVariable Long eventId, @Valid @RequestBody TicketTypeRequest req,
                                          Authentication auth) {
        return eventService.createTicketType(eventId, req, auth);
    }

    @PutMapping("/api/ticket-types/{id}")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public TicketTypeDto updateTicketType(@PathVariable Long id, @Valid @RequestBody TicketTypeRequest req,
                                          Authentication auth) {
        return eventService.updateTicketType(id, req, auth);
    }

    @DeleteMapping("/api/ticket-types/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public void deleteTicketType(@PathVariable Long id, Authentication auth) {
        eventService.deleteTicketType(id, auth);
    }
}
