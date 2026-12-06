package it.eventhub.stats;

import it.eventhub.stats.StatsDtos.EventStatsDto;
import it.eventhub.stats.StatsDtos.OrganizerStatsDto;
import it.eventhub.stats.StatsRepository.MonthSales;
import it.eventhub.stats.StatsRepository.OrganizerRevenue;
import it.eventhub.stats.StatsRepository.TrendingEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Statistics. Access: SecurityConfig gives the URL rules (/api/admin/** ADMIN, /api/organizer/** ORGANIZER or
 * ADMIN, /api/stats/** and /api/events/trending public); @PreAuthorize repeats the role next to the method.
 */
@RestController
@RequiredArgsConstructor
public class StatsController {

    private static final String ORGANIZER_OR_ADMIN = "hasAnyRole('ORGANIZER', 'ADMIN')";
    private static final String ADMIN = "hasRole('ADMIN')";

    private final StatsService statsService;

    // Owner of the event or ADMIN (ownership checked in StatsService).
    @GetMapping("/api/events/{id}/stats")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public EventStatsDto eventStats(@PathVariable Long id, Authentication auth) {
        return statsService.eventStats(id, auth);
    }

    @GetMapping("/api/organizer/stats")
    @PreAuthorize(ORGANIZER_OR_ADMIN)
    public OrganizerStatsDto organizerStats(@RequestParam(required = false) Long organizerId, Authentication auth) {
        return statsService.organizerStats(organizerId, auth);
    }

    @GetMapping("/api/admin/stats/top-organizers")
    @PreAuthorize(ADMIN)
    public List<OrganizerRevenue> topOrganizers(@RequestParam(defaultValue = "5") int limit) {
        return statsService.topOrganizers(limit);
    }

    @GetMapping("/api/admin/stats/sales-by-month")
    @PreAuthorize(ADMIN)
    public List<MonthSales> salesByMonth(@RequestParam int year) {
        return statsService.salesByMonth(year);
    }

    @GetMapping("/api/stats/categories")
    public List<CategoryStatsDto> categories() {
        return statsService.categories();
    }

    @GetMapping("/api/events/trending")
    public List<TrendingEvent> trending(@RequestParam(defaultValue = "10") int limit) {
        return statsService.trending(limit);
    }
}
