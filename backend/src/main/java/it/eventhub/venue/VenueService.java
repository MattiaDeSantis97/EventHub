package it.eventhub.venue;

import it.eventhub.domain.EventRepository;
import it.eventhub.domain.Venue;
import it.eventhub.domain.VenueRepository;
import it.eventhub.external.ExternalServiceException;
import it.eventhub.external.NominatimClient;
import it.eventhub.external.NominatimClient.Coordinates;
import it.eventhub.venue.VenueDtos.VenueDto;
import it.eventhub.venue.VenueDtos.VenueRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Slf4j
@Service
@RequiredArgsConstructor
public class VenueService {

    private final VenueRepository venues;
    private final EventRepository events;
    private final NominatimClient nominatim;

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
        if (req.latitude() == null) { // coordinates given by the client always win
            tryGeocode(v);
        }
        return VenueDto.from(venues.save(v));
    }

    /**
     * Without coordinates in the body: geocode again only if the address changed (or there were none),
     * otherwise keep the old ones, so a PUT that only renames the venue does not lose them or call Nominatim.
     */
    @Transactional
    public VenueDto update(Long id, VenueRequest req) {
        Venue v = getById(id);
        String oldAddress = fullAddress(v);
        Double oldLat = v.getLatitude();
        Double oldLng = v.getLongitude();
        copy(req, v);
        if (req.latitude() == null) {
            if (oldLat != null && fullAddress(v).equals(oldAddress)) {
                v.setLatitude(oldLat);
                v.setLongitude(oldLng);
            } else {
                tryGeocode(v);
            }
        }
        return VenueDto.from(v);
    }

    /** Explicit retry (POST /api/venues/{id}/geocode): here the external data is the whole point, so errors surface. */
    @Transactional
    public VenueDto geocode(Long id) {
        Venue v = getById(id);
        Coordinates c = nominatim.geocode(fullAddress(v)) // service down -> ExternalServiceException -> 503
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "The geocoding service found no place for this address"));
        v.setLatitude(c.latitude());
        v.setLongitude(c.longitude());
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

    /**
     * Auto-geocoding on create/update is a bonus: if Nominatim is down or finds nothing the venue is
     * still saved, without coordinates (the organizer can retry later with POST /geocode).
     * Note: the HTTP call happens inside the DB transaction (max ~6s with the timeouts); acceptable for
     * a rare admin write, a high-traffic write would call the service before opening the transaction.
     */
    private void tryGeocode(Venue v) {
        try {
            nominatim.geocode(fullAddress(v)).ifPresent(c -> {
                v.setLatitude(c.latitude());
                v.setLongitude(c.longitude());
            });
        } catch (ExternalServiceException e) {
            log.warn("Venue saved without coordinates: {}", e.getMessage());
        }
    }

    private static String fullAddress(Venue v) {
        return v.getAddress() + ", " + v.getCity() + ", " + v.getCountry();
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
