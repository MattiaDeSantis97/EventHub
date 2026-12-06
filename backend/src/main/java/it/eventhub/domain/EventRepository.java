package it.eventhub.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long>, JpaSpecificationExecutor<Event> {

    // @EntityGraph: venue, category and organizer come in the same SELECT (JOIN), not one query each per event.
    // Ticket types are a collection, so they use @BatchSize on Event instead (a JOIN would break pagination).
    // Redeclared from JpaSpecificationExecutor only to add the @EntityGraph to the search (event/EventSpecs).
    @Override
    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    Page<Event> findAll(Specification<Event> spec, Pageable pageable);

    /**
     * Technique B: JPQL with subqueries. Upcoming PUBLISHED events in a category where the user already has a
     * PAID ticket (first subquery), minus the events the user already bought (second subquery).
     */
    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    @Query("""
            select e from Event e
            where e.status = :published and e.startAt > :now
              and e.category.id in (select tt.event.category.id from Ticket t join t.order o join t.ticketType tt
                                    where o.user.email = :email and o.status = :paid)
              and e.id not in (select tt.event.id from Ticket t join t.order o join t.ticketType tt
                               where o.user.email = :email and o.status = :paid)
            order by e.startAt, e.id""")
    List<Event> recommendedFor(String email, Event.Status published, Order.Status paid, Instant now, Limit limit);

    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    Page<Event> findByOrganizerEmail(String email, Pageable pageable);

    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    Optional<Event> findWithDetailsById(Long id);

    boolean existsByVenueId(Long venueId);

    boolean existsByCategoryId(Long categoryId);
}
