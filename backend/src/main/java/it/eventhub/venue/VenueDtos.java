package it.eventhub.venue;

import it.eventhub.domain.Venue;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class VenueDtos {

    private VenueDtos() {
    }

    // Same limits as the CHECK constraints in V2__domain.sql, so bad input is a clear 400, not a DB error.
    public record VenueRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Size(max = 300) String address,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 100) String country,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude,
            @Positive Integer capacity) {

        // Both or none: with none the server looks them up from the address (Nominatim).
        @AssertTrue(message = "latitude and longitude must be given together")
        public boolean isCoordinatesComplete() {
            return (latitude == null) == (longitude == null);
        }
    }

    public record VenueDto(Long id, String name, String address, String city, String country,
                           Double latitude, Double longitude, Integer capacity) {

        public static VenueDto from(Venue v) {
            return new VenueDto(v.getId(), v.getName(), v.getAddress(), v.getCity(), v.getCountry(),
                    v.getLatitude(), v.getLongitude(), v.getCapacity());
        }
    }
}
