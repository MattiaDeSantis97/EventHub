package it.eventhub.external;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.util.Optional;

/**
 * Geocoding with Nominatim (OpenStreetMap): address text -> latitude/longitude.
 * Usage policy: max 1 request per second, a User-Agent that identifies the application, no bulk jobs.
 * We call it only when a venue is written or on explicit retry, and geocode() waits so two calls
 * are at least "min-interval" apart.
 */
@Component
public class NominatimClient {

    public record Coordinates(double latitude, double longitude) {
    }

    /** One element of the JSON array. Nominatim sends lat/lon as strings ("45.43"): Jackson converts them. */
    record Place(Double lat, Double lon) {
    }

    private static final String SERVICE = "Geocoding service";

    private final RestClient http;
    private final long minIntervalMs;
    private long lastCallAt; // guarded by "synchronized" on geocode()

    public NominatimClient(RestClient.Builder builder, ClientHttpRequestFactory externalRequestFactory,
                           @Value("${app.external.nominatim.base-url}") String baseUrl,
                           @Value("${app.external.user-agent}") String userAgent,
                           @Value("${app.external.nominatim.min-interval}") Duration minInterval) {
        this.http = builder.requestFactory(externalRequestFactory)
                .baseUrl(baseUrl)
                .defaultHeader(HttpHeaders.USER_AGENT, userAgent)
                .build();
        this.minIntervalMs = minInterval.toMillis();
    }

    /**
     * Empty when the address is not found. Throws ExternalServiceException when the service is down,
     * slow or answers with something unexpected.
     */
    // Limit: one global lock = max 1 req/s for this app instance; several instances would need a shared limiter.
    public synchronized Optional<Coordinates> geocode(String address) {
        waitForRateLimit();
        try {
            // {q} is a URI variable: Spring encodes it (spaces, commas, accents), no manual escaping.
            Place[] places = http.get()
                    .uri("/search?q={q}&format=jsonv2&limit=1", address)
                    .retrieve()
                    .body(Place[].class);
            if (places == null || places.length == 0) {
                return Optional.empty();
            }
            Place p = places[0];
            if (p.lat() == null || p.lon() == null) {
                throw new ExternalServiceException(SERVICE, "result without coordinates");
            }
            return Optional.of(new Coordinates(p.lat(), p.lon()));
        } catch (RestClientException e) { // timeout, connection refused, 4xx/5xx, unreadable JSON
            throw new ExternalServiceException(SERVICE, e);
        } finally {
            lastCallAt = System.currentTimeMillis();
        }
    }

    private void waitForRateLimit() {
        long wait = lastCallAt + minIntervalMs - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ExternalServiceException(SERVICE, "interrupted");
            }
        }
    }
}
