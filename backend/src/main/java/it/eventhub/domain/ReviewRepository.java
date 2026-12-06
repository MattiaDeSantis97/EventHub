package it.eventhub.domain;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface ReviewRepository extends JpaRepository<Review, Long> {

    /** One row of ratingStats: Spring fills it from the "as ..." aliases of the query. */
    interface RatingStats {
        Long getEventId();

        Double getAverage();

        long getCount();
    }

    // The reviewer comes in the same SELECT (JOIN): no extra query per review.
    @EntityGraph(attributePaths = "user")
    Page<Review> findByEventId(Long eventId, Pageable pageable);

    // Reviews of many events at once (GraphQL batch loading), reviewer in the same SELECT.
    @EntityGraph(attributePaths = "user")
    List<Review> findByEventIdInOrderByCreatedAtDesc(Collection<Long> eventIds);

    boolean existsByUserEmailAndEventId(String email, Long eventId);

    /** Average and count for many events in ONE query (GROUP BY), so an event page does not do one query per event. */
    @Query("""
            select r.event.id as eventId, avg(r.rating) as average, count(r) as count
            from Review r
            where r.event.id in :eventIds
            group by r.event.id""")
    List<RatingStats> ratingStats(Collection<Long> eventIds);
}
