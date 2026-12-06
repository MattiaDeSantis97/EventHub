package it.eventhub.stats;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * DTO filled directly by the JPQL "select new ..." in StatsRepository.categoryStats (constructor projection).
 * Top-level class because the JPQL needs its fully qualified name.
 */
public record CategoryStatsDto(Long categoryId, String name, long publishedEvents, BigDecimal averageBasePrice) {

    /** Constructor used by the query: JPQL avg() returns Double, null when the category has no events (-> 0). */
    public CategoryStatsDto(Long categoryId, String name, Long publishedEvents, Double averageBasePrice) {
        this(categoryId, name, publishedEvents,
                averageBasePrice == null ? BigDecimal.ZERO.setScale(2)
                        : BigDecimal.valueOf(averageBasePrice).setScale(2, RoundingMode.HALF_UP));
    }
}
