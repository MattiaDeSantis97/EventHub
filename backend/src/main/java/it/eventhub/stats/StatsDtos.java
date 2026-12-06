package it.eventhub.stats;

import it.eventhub.stats.StatsRepository.EventRevenue;
import it.eventhub.stats.StatsRepository.TicketTypeSales;

import java.math.BigDecimal;
import java.util.List;

public final class StatsDtos {

    private StatsDtos() {
    }

    /** GET /api/events/{id}/stats. averageRating null without reviews (1 decimal otherwise). */
    public record EventStatsDto(Long eventId, long ticketsSold, BigDecimal revenue, long ordersCount,
                                Double averageRating, long reviewCount, List<TicketTypeSales> ticketTypes) {
    }

    /** GET /api/organizer/stats: totals + one row per event (highest revenue first). */
    public record OrganizerStatsDto(Long organizerId, int eventsCount, long ticketsSold, BigDecimal revenue,
                                    List<EventRevenue> events) {
    }
}
