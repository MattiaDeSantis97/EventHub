package it.eventhub.venue;

import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Venue;
import it.eventhub.domain.VenueRepository;
import it.eventhub.venue.VenueDtos.VenueDto;
import it.eventhub.venue.VenueDtos.VenueRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class VenueService {

    private final VenueRepository venues;
    private final EventRepository events;

    @Transactional(readOnly = true)
    public Page<VenueDto> list(Pageable pageable) {
        return venues.findAll(pageable).map(VenueDto::from);
    }

    @Transactional(readOnly = true)
    public VenueDto get(Long id) {
        return VenueDto.from(getById(id));
    }

    @Transactional
    public VenueDto create(VenueRequest req) {
        Venue v = new Venue();
        copy(req, v);
        return VenueDto.from(venues.save(v));
    }

    @Transactional
    public VenueDto update(Long id, VenueRequest req) {
        Venue v = getById(id);
        copy(req, v);
        return VenueDto.from(v);
    }

    @Transactional
    public void delete(Long id) {
        Venue v = getById(id);
        if (events.existsByVenueId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Venue is used by some events");
        }
        venues.delete(v);
    }

    /** Finds the venue or throws 404. Also used by EventService. */
    public Venue getById(Long id) {
        return venues.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Venue not found"));
    }

    private static void copy(VenueRequest req, Venue v) {
        v.setName(req.name().trim());
        v.setAddress(req.address().trim());
        v.setCity(req.city().trim());
        v.setCountry(req.country().trim());
        v.setLatitude(req.latitude());
        v.setLongitude(req.longitude());
        v.setCapacity(req.capacity());
    }
}
