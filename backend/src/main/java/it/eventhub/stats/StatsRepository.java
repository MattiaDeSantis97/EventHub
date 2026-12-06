package it.eventhub.stats;

import it.eventhub.domain.Event;
import it.eventhub.domain.Order;
import it.eventhub.domain.Ticket;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

/**
 * All aggregation queries (statistics). They return projections (only the columns needed), never entities:
 * nothing is loaded into the persistence context and there is no lazy loading, so no N+1.
 * Revenue always counts only PAID orders and uses tickets.price (what the buyer really paid).
 * Plain Repository (not JpaRepository): read-only, no save/delete methods are exposed.
 */
public interface StatsRepository extends Repository<Ticket, Long> {

    // ---------- projections: Spring fills each getter from the "as xxx" alias with the same name ----------

    interface EventSales {
        long getTicketsSold();

        BigDecimal getRevenue();

        long getOrdersCount();
    }

    interface TicketTypeSales {
        Long getId();

        String getName();

        int getSold();

        int getTotal();

        /** Sell-through %, 1 decimal. A default method: computed in Java from the two columns above. */
        default BigDecimal getSellThroughPercent() {
            return BigDecimal.valueOf(getSold() * 100L).divide(BigDecimal.valueOf(getTotal()), 1, RoundingMode.HALF_UP);
        }
    }

    interface EventRevenue {
        Long getEventId();

        String getTitle();

        Event.Status getStatus();

        long getTicketsSold();

        BigDecimal getRevenue();
    }

    interface OrganizerRevenue {
        Long getOrganizerId();

        String getFirstName();

        String getLastName();

        long getTicketsSold();

        BigDecimal getRevenue();
    }

    interface MonthSales {
        String getMonth();

        long getTicketsSold();

        BigDecimal getRevenue();
    }

    interface TrendingEvent {
        Long getId();

        String getTitle();

        Instant getStartAt();

        long getTicketsSold();

        Double getAverageRating();
    }

    // ---------- Technique B: JPQL + projections ----------

    // Technique B (JPQL, interface projection): one row with three aggregates; coalesce = 0 instead of null.
    @Query("""
            select count(t) as ticketsSold, coalesce(sum(t.price), 0) as revenue, count(distinct o.id) as ordersCount
            from Ticket t join t.order o
            where t.ticketType.event.id = :eventId and o.status = :paid""")
    EventSales eventSales(Long eventId, Order.Status paid);

    // Technique B (JPQL, interface projection): sold/total per ticket type, no TicketType entity loaded.
    @Query("""
            select tt.id as id, tt.name as name, tt.quantitySold as sold, tt.quantityTotal as total
            from TicketType tt
            where tt.event.id = :eventId
            order by tt.id""")
    List<TicketTypeSales> ticketTypeSales(Long eventId);

    // Technique B (JPQL, LEFT JOIN + conditional aggregation): every event of the organizer, also with 0 sales;
    // CASE WHEN counts only tickets of PAID orders. Highest revenue first.
    @Query("""
            select e.id as eventId, e.title as title, e.status as status,
                   count(case when o.status = :paid then t.id end) as ticketsSold,
                   coalesce(sum(case when o.status = :paid then t.price end), 0) as revenue
            from Event e
              left join e.ticketTypes tt
              left join Ticket t on t.ticketType = tt
              left join t.order o
            where e.organizer.id = :organizerId
            group by e.id, e.title, e.status
            order by revenue desc, e.id""")
    List<EventRevenue> organizerEvents(Long organizerId, Order.Status paid);

    // Technique B (JPQL, GROUP BY + ORDER BY aggregate + Limit): organizers ranked by PAID revenue.
    @Query("""
            select u.id as organizerId, u.firstName as firstName, u.lastName as lastName,
                   count(t) as ticketsSold, sum(t.price) as revenue
            from Ticket t join t.order o join t.ticketType tt join tt.event e join e.organizer u
            where o.status = :paid
            group by u.id, u.firstName, u.lastName
            order by revenue desc, u.id""")
    List<OrganizerRevenue> topOrganizers(Order.Status paid, Limit limit);

    // Technique B (JPQL, DTO constructor projection "select new"): LEFT JOIN with the condition in ON keeps
    // categories with no published events (count 0).
    @Query("""
            select new it.eventhub.stats.CategoryStatsDto(c.id, c.name, count(e.id), avg(e.basePrice))
            from Category c left join Event e on e.category = c and e.status = :published
            group by c.id, c.name
            order by c.name""")
    List<CategoryStatsDto> categoryStats(Event.Status published);

    // ---------- Technique C: native SQL (PostgreSQL-only features) ----------

    // Technique C (native SQL): generate_series makes the 12 months, the CTE sums PAID sales per month with
    // date_trunc, LEFT JOIN keeps the months with no sales (0). Months are in UTC. The WHERE on created_at is a
    // plain range (no function on the column) so the index on orders(status, created_at) can be used.
    @Query(nativeQuery = true, value = """
            with sales as (
                select date_trunc('month', o.created_at at time zone 'UTC') as month,
                       count(t.id) as tickets, sum(t.price) as revenue
                from orders o
                join tickets t on t.order_id = o.id
                where o.status = 'PAID'
                  and o.created_at >= make_timestamptz(:year, 1, 1, 0, 0, 0, 'UTC')
                  and o.created_at <  make_timestamptz(:year + 1, 1, 1, 0, 0, 0, 'UTC')
                group by 1
            )
            select to_char(m.month, 'YYYY-MM') as "month",
                   coalesce(s.tickets, 0)      as "ticketsSold",
                   coalesce(s.revenue, 0)      as "revenue"
            from generate_series(make_timestamp(:year, 1, 1, 0, 0, 0),
                                 make_timestamp(:year, 12, 1, 0, 0, 0),
                                 interval '1 month') as m(month)
            left join sales s on s.month = m.month
            order by m.month""")
    List<MonthSales> salesByMonth(int year);

    // Technique C (native SQL, two CTEs): tickets of PAID orders created in the last 30 days per event, joined to
    // upcoming PUBLISHED events; ties broken by average rating (events without reviews last), then by date.
    @Query(nativeQuery = true, value = """
            with recent as (
                select tt.event_id, count(*) as sold
                from tickets t
                join orders o        on o.id = t.order_id
                join ticket_types tt on tt.id = t.ticket_type_id
                where o.status = 'PAID' and o.created_at >= now() - interval '30 days'
                group by tt.event_id
            ),
            ratings as (
                select event_id, round(avg(rating), 1) as avg_rating
                from reviews
                group by event_id
            )
            select e.id          as "id",
                   e.title       as "title",
                   e.start_at    as "startAt",
                   r.sold        as "ticketsSold",
                   rt.avg_rating as "averageRating"
            from events e
            join recent r       on r.event_id = e.id
            left join ratings rt on rt.event_id = e.id
            where e.status = 'PUBLISHED' and e.start_at > now()
            order by r.sold desc, rt.avg_rating desc nulls last, e.start_at, e.id
            limit :limit""")
    List<TrendingEvent> trending(int limit);
}
