package it.eventhub.venue;

import it.eventhub.venue.VenueDtos.VenueDto;
import it.eventhub.venue.VenueDtos.VenueRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/venues")
@RequiredArgsConstructor
public class VenueController {

    private final VenueService venueService;

    // GETs are public (SecurityConfig).
    @GetMapping
    public Page<VenueDto> list(@PageableDefault(size = 20, sort = "name", direction = Sort.Direction.ASC) Pageable pageable) {
        return venueService.list(pageable);
    }

    @GetMapping("/{id}")
    public VenueDto get(@PathVariable Long id) {
        return venueService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public VenueDto create(@Valid @RequestBody VenueRequest req) {
        return venueService.create(req);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public VenueDto update(@PathVariable Long id, @Valid @RequestBody VenueRequest req) {
        return venueService.update(id, req);
    }

    // Retry geocoding on demand: 200 with the new coordinates, 422 if the address is not found, 503 if Nominatim is down.
    @PostMapping("/{id}/geocode")
    @PreAuthorize("hasAnyRole('ORGANIZER', 'ADMIN')")
    public VenueDto geocode(@PathVariable Long id) {
        return venueService.geocode(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void delete(@PathVariable Long id) {
        venueService.delete(id);
    }
}
