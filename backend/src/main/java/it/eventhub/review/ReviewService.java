package it.eventhub.review;

import it.eventhub.auth.UserService;
import it.eventhub.domain.Event;
import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Order;
import it.eventhub.domain.Review;
import it.eventhub.domain.ReviewRepository;
import it.eventhub.domain.TicketRepository;
import it.eventhub.event.EventService;
import it.eventhub.review.ReviewDtos.ReviewDto;
import it.eventhub.review.ReviewDtos.ReviewRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository reviews;
    private final TicketRepository tickets;
    private final EventRepository events;
    private final UserService userService;

    /**
     * Rules, in this order:
     * 1. no ticket in a PAID order for this event -> 403 (you are not allowed: you did not attend);
     * 2. event not ended yet -> 409 (allowed, but not now: the state of the event is wrong);
     * 3. already reviewed -> 409 (also UNIQUE (user_id, event_id) in the DB as a safety net).
     */
    @Transactional
    public ReviewDto create(Long eventId, ReviewRequest req, String email) {
        Event event = events.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        if (!tickets.existsByOrderUserEmailAndOrderStatusAndTicketTypeEventId(email, Order.Status.PAID, eventId)) {
            throw new AccessDeniedException("Only people with a ticket for this event can review it");
        }
        if (event.getEndAt().isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The event has not ended yet");
        }
        if (reviews.existsByUserEmailAndEventId(email, eventId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already reviewed this event");
        }
        Review r = new Review();
        r.setUser(userService.getByEmail(email));
        r.setEvent(event);
        copy(req, r);
        return ReviewDto.from(reviews.save(r));
    }

    @Transactional(readOnly = true)
    public Page<ReviewDto> listForEvent(Long eventId, Pageable pageable) {
        return reviews.findByEventId(eventId, pageable).map(ReviewDto::from);
    }

    /** Reviews of many events with ONE query, grouped by event id, newest first (GraphQL batch loading). */
    @Transactional(readOnly = true)
    public Map<Long, List<ReviewDto>> listForEvents(Collection<Long> eventIds) {
        return reviews.findByEventIdInOrderByCreatedAtDesc(eventIds).stream()
                .map(ReviewDto::from)
                .collect(Collectors.groupingBy(ReviewDto::eventId, Collectors.toList()));
    }

    @Transactional
    public ReviewDto update(Long id, ReviewRequest req, Authentication auth) {
        Review r = getAsAuthorOrAdmin(id, auth);
        copy(req, r);
        return ReviewDto.from(r);
    }

    @Transactional
    public void delete(Long id, Authentication auth) {
        reviews.delete(getAsAuthorOrAdmin(id, auth));
    }

    /** 404 if missing, 403 if it is someone else's review (reviews are public, hiding them makes no sense). */
    private Review getAsAuthorOrAdmin(Long id, Authentication auth) {
        Review r = reviews.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Review not found"));
        if (!EventService.isAdmin(auth) && !r.getUser().getEmail().equals(auth.getName())) {
            throw new AccessDeniedException("Only the author or an ADMIN can change this review");
        }
        return r;
    }

    private static void copy(ReviewRequest req, Review r) {
        r.setRating(req.rating());
        r.setComment(req.comment() != null && !req.comment().isBlank() ? req.comment().trim() : null);
    }
}
