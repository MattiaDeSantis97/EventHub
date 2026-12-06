package it.eventhub.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    Page<Order> findByUserEmail(String email, Pageable pageable);

    /** SELECT ... FOR UPDATE: two cancels of the same order run one after the other, never together. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Order> findLockedById(Long id);

    /** Orders with at least one ticket of the event. DISTINCT: an order with 3 tickets is still one order. */
    @Query(value = "select distinct o from Order o join o.tickets t where t.ticketType.event.id = :eventId",
            countQuery = "select count(distinct o) from Order o join o.tickets t where t.ticketType.event.id = :eventId")
    Page<Order> findByEventId(Long eventId, Pageable pageable);
}
