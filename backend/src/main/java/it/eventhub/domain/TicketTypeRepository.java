package it.eventhub.domain;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TicketTypeRepository extends JpaRepository<TicketType, Long> {

    /**
     * SELECT ... FOR UPDATE on the ticket type row. Another transaction that asks for the same row waits
     * until this one commits or rolls back, so two buyers never read the same quantity_sold at the same time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TicketType> findLockedById(Long id);

    List<TicketType> findByEventIdInOrderById(Collection<Long> eventIds);
}
