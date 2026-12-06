package it.eventhub.stats;

import it.eventhub.auth.UserService;
import it.eventhub.domain.Event;
import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Order;
import it.eventhub.domain.ReviewRepository;
import it.eventhub.domain.ReviewRepository.RatingStats;
import it.eventhub.event.EventService;
import it.eventhub.stats.StatsDtos.EventStatsDto;
import it.eventhub.stats.StatsDtos.OrganizerStatsDto;
import it.eventhub.stats.StatsRepository.EventRevenue;
import it.eventhub.stats.StatsRepository.MonthSales;
import it.eventhub.stats.StatsRepository.OrganizerRevenue;
import it.eventhub.stats.StatsRepository.TrendingEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

/**
 * Statistics. The SQL is in StatsRepository; here only authorization, parameter checks and small totals.
 * Note: revenue sums amounts as they are, assuming one currency (EUR); group by currency if that changes.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StatsService {

    static final int MAX_LIMIT = 50;

    private final StatsRepository stats;
    private final EventRepository events;
    private final ReviewRepository reviews;
    private final EventService eventService;
    private final UserService userService;

    /** Owner of the event or ADMIN (403 otherwise), 404 if the event does not exist. */
    public EventStatsDto eventStats(Long eventId, Authentication auth) {
        Event e = events.findById(eventId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        eventService.requireOwnerOrAdmin(e, auth);
        var sales = stats.eventSales(eventId, Order.Status.PAID);
        RatingStats rating = reviews.ratingStats(List.of(eventId)).stream().findFirst().orElse(null);
        return new EventStatsDto(eventId, sales.getTicketsSold(), sales.getRevenue(), sales.getOrdersCount(),
                rating != null ? Math.round(rating.getAverage() * 10) / 10.0 : null,
                rating != null ? rating.getCount() : 0,
                stats.ticketTypeSales(eventId));
    }

    /** Own stats; only an ADMIN may ask for another organizer with organizerId. */
    public OrganizerStatsDto organizerStats(Long organizerId, Authentication auth) {
        Long me = userService.getByEmail(auth.getName()).getId();
        Long target = organizerId != null ? organizerId : me;
        if (!target.equals(me) && !EventService.isAdmin(auth)) {
            throw new AccessDeniedException("Only an ADMIN can see another organizer's stats");
        }
        List<EventRevenue> rows = stats.organizerEvents(target, Order.Status.PAID);
        // Totals = sums of the per-event rows already loaded: no second query.
        long tickets = rows.stream().mapToLong(EventRevenue::getTicketsSold).sum();
        BigDecimal revenue = rows.stream().map(EventRevenue::getRevenue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrganizerStatsDto(target, rows.size(), tickets, revenue, rows);
    }

    public List<OrganizerRevenue> topOrganizers(int limit) {
        return stats.topOrganizers(Order.Status.PAID, Limit.of(clamp(limit)));
    }

    public List<CategoryStatsDto> categories() {
        return stats.categoryStats(Event.Status.PUBLISHED);
    }

    public List<MonthSales> salesByMonth(int year) {
        if (year < 2000 || year > 2100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "year must be between 2000 and 2100");
        }
        return stats.salesByMonth(year);
    }

    public List<TrendingEvent> trending(int limit) {
        return stats.trending(clamp(limit));
    }

    /** limit outside 1..50 is brought back into range instead of failing. */
    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }
}
