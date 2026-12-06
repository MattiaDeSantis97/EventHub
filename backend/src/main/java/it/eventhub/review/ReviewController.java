package it.eventhub.review;

import it.eventhub.review.ReviewDtos.ReviewDto;
import it.eventhub.review.ReviewDtos.ReviewRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Reviews. The list is public (SecurityConfig), writing needs a logged-in user. */
@RestController
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @PostMapping("/api/events/{eventId}/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewDto create(@PathVariable Long eventId, @Valid @RequestBody ReviewRequest req, Authentication auth) {
        return reviewService.create(eventId, req, auth.getName());
    }

    // Public, newest first.
    @GetMapping("/api/events/{eventId}/reviews")
    public Page<ReviewDto> list(@PathVariable Long eventId,
                                @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return reviewService.listForEvent(eventId, pageable);
    }

    @PutMapping("/api/reviews/{id}")
    public ReviewDto update(@PathVariable Long id, @Valid @RequestBody ReviewRequest req, Authentication auth) {
        return reviewService.update(id, req, auth);
    }

    @DeleteMapping("/api/reviews/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, Authentication auth) {
        reviewService.delete(id, auth);
    }
}
