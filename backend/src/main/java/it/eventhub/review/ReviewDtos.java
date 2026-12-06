package it.eventhub.review;

import it.eventhub.domain.Review;
import it.eventhub.domain.User;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public final class ReviewDtos {

    private ReviewDtos() {
    }

    /** Body of POST and PUT. Same limits as the CHECK (rating BETWEEN 1 AND 5) in V2__domain.sql. */
    public record ReviewRequest(@NotNull @Min(1) @Max(5) Integer rating, @Size(max = 1000) String comment) {
    }

    /**
     * Public shape of a review. Privacy: the reviewer is only "Mario R." (first name + last initial),
     * never the email, the full surname or the user id.
     */
    public record ReviewDto(Long id, Long eventId, int rating, String comment, Instant createdAt, String reviewer) {

        public static ReviewDto from(Review r) {
            User u = r.getUser();
            return new ReviewDto(r.getId(), r.getEvent().getId(), r.getRating(), r.getComment(), r.getCreatedAt(),
                    u.getFirstName() + " " + u.getLastName().charAt(0) + ".");
        }
    }
}
