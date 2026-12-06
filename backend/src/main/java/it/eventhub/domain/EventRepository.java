package it.eventhub.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface EventRepository extends JpaRepository<Event, Long> {

    // @EntityGraph: venue, category and organizer come in the same SELECT (JOIN), not one query each per event.
    // Ticket types are a collection, so they use @BatchSize on Event instead (a JOIN would break pagination).
    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    Page<Event> findByStatus(Event.Status status, Pageable pageable);

    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    Page<Event> findByOrganizerEmail(String email, Pageable pageable);

    @EntityGraph(attributePaths = {"venue", "category", "organizer"})
    Optional<Event> findWithDetailsById(Long id);

    boolean existsByVenueId(Long venueId);

    boolean existsByCategoryId(Long categoryId);
}
