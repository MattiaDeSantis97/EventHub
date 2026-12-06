package it.eventhub.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;

public interface TicketRepository extends JpaRepository<Ticket, Long> {

    /** Result of salesOf: Spring fills it from the "as ticketsSold" / "as revenue" aliases. */
    interface SalesSummary {
        long getTicketsSold();

        BigDecimal getRevenue();
    }

    // Order, ticket type and event in the same SELECT: no extra query per ticket.
    @EntityGraph(attributePaths = {"order", "ticketType", "ticketType.event"})
    Page<Ticket> findByOrderUserEmail(String email, Pageable pageable);

    /** True if the user has at least one ticket of the event in a PAID order (used by reviews). */
    boolean existsByOrderUserEmailAndOrderStatusAndTicketTypeEventId(String email, Order.Status status, Long eventId);

    @Query("""
            select count(t) as ticketsSold, coalesce(sum(t.price), 0) as revenue
            from Ticket t
            where t.ticketType.event.id = :eventId and t.order.status = :status""")
    SalesSummary salesOf(Long eventId, Order.Status status);
}
