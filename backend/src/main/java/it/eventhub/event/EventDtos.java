package it.eventhub.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import it.eventhub.category.CategoryDtos.CategoryDto;
import it.eventhub.domain.Concert;
import it.eventhub.domain.Conference;
import it.eventhub.domain.Event;
import it.eventhub.domain.ReviewRepository.RatingStats;
import it.eventhub.domain.TicketType;
import it.eventhub.domain.User;
import it.eventhub.external.FrankfurterClient.ExchangeRate;
import it.eventhub.external.OpenMeteoClient;
import it.eventhub.external.OpenMeteoClient.DailyForecast;
import it.eventhub.venue.VenueDtos.VenueDto;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class EventDtos {

    private EventDtos() {
    }

    /** JSON discriminator: tells which subclass of Event (JOINED inheritance) to create. */
    public enum EventType { CONCERT, CONFERENCE }

    /**
     * Body of POST and PUT /api/events. One flat record: common fields + the fields of both types.
     * The fields of the other type are simply ignored.
     */
    public record EventRequest(
            @NotNull EventType type,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 5000) String description,
            @NotNull @Future Instant startAt,
            @NotNull Instant endAt,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal basePrice,
            @Pattern(regexp = "[A-Z]{3}", message = "must be a 3-letter code like EUR") String currency,
            @NotNull Long venueId,
            @NotNull Long categoryId,
            @Size(max = 200) String artist,
            @Size(max = 100) String genre,
            @Size(max = 5000) String speakers,
            @Size(max = 10000) String agenda) {

        // Checks that need two fields. Bean Validation reads "isXxx()" methods like fields:
        // if one returns false the error appears in "details" under the name "xxx".
        @AssertTrue(message = "endAt must be after startAt")
        public boolean isEndAfterStart() {
            return startAt == null || endAt == null || endAt.isAfter(startAt);
        }

        @AssertTrue(message = "artist is required for a CONCERT")
        public boolean isArtistGiven() {
            return type != EventType.CONCERT || (artist != null && !artist.isBlank());
        }
    }

    /**
     * Optional filters of GET /api/events, read from the query string (?q=...&city=...). Null = filter not used.
     * from/to are ISO instants (2027-01-31T00:00:00Z) on startAt; prices are on basePrice; all bounds inclusive.
     */
    public record EventSearch(String q, String city, Long categoryId, EventType type,
                              BigDecimal minPrice, BigDecimal maxPrice, Instant from, Instant to,
                              Long organizerId, Boolean onlyAvailable) {
    }

    public record OrganizerDto(Long id, String firstName, String lastName) {
    }

    public record TicketTypeRequest(
            @NotBlank @Size(max = 100) String name,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
            @NotNull @Min(1) Integer quantityTotal) {
    }

    public record TicketTypeDto(Long id, String name, BigDecimal price, int quantityTotal, int quantitySold,
                                ConvertedPrice convertedPrice) {

        public static TicketTypeDto from(TicketType t) {
            return from(t, null);
        }

        public static TicketTypeDto from(TicketType t, ExchangeRate rate) {
            return new TicketTypeDto(t.getId(), t.getName(), t.getPrice(), t.getQuantityTotal(), t.getQuantitySold(),
                    ConvertedPrice.of(t.getPrice(), rate));
        }
    }

    /** A price in the currency asked with ?currency=XXX. Rounded to 2 decimals (HALF_EVEN, "banker's rounding"). */
    public record ConvertedPrice(BigDecimal amount, String currency, BigDecimal rate, LocalDate rateDate) {

        /** null when no conversion was asked or the rate service was down. */
        static ConvertedPrice of(BigDecimal price, ExchangeRate rate) {
            return rate == null ? null : new ConvertedPrice(price.multiply(rate.rate()).setScale(2, RoundingMode.HALF_EVEN),
                    rate.currency(), rate.rate(), rate.date());
        }
    }

    /**
     * GET /api/events/{id}/weather. Either available=false with a reason, or the forecast for the event day.
     * Null fields are not written in the JSON.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record WeatherDto(boolean available, String reason, LocalDate date, Double tempMax, Double tempMin,
                             Integer precipitationProbability, String weatherDescription, Boolean outdoorRisk,
                             String source) {

        /** From this rain probability (%) an outdoor event is flagged as risky for the organizer. */
        static final int OUTDOOR_RISK_PRECIPITATION = 60;

        static WeatherDto unavailable(String reason) {
            return new WeatherDto(false, reason, null, null, null, null, null, null, null);
        }

        static WeatherDto from(DailyForecast f) {
            Integer rain = f.precipitationProbability();
            return new WeatherDto(true, null, f.date(), f.tempMax(), f.tempMin(), rain,
                    OpenMeteoClient.describe(f.weatherCode()), rain != null && rain >= OUTDOOR_RISK_PRECIPITATION,
                    "open-meteo");
        }
    }

    /**
     * Type-specific fields are null when they do not belong to the event's type.
     * averageRating is null when there are no reviews (rounded to 1 decimal otherwise).
     */
    public record EventDto(Long id, EventType type, String title, String description, Instant startAt, Instant endAt,
                           Event.Status status, BigDecimal basePrice, String currency,
                           VenueDto venue, CategoryDto category, OrganizerDto organizer,
                           String artist, String genre, String speakers, String agenda,
                           List<TicketTypeDto> ticketTypes, Double averageRating, long reviewCount,
                           ConvertedPrice convertedPrice) {

        /** No review data (new event). */
        public static EventDto from(Event e) {
            return from(e, null, null);
        }

        /** rate: from the event currency to the one asked with ?currency (null = no conversion). */
        public static EventDto from(Event e, RatingStats stats, ExchangeRate rate) {
            Concert concert = e instanceof Concert c ? c : null;
            Conference conference = e instanceof Conference c ? c : null;
            User o = e.getOrganizer();
            return new EventDto(e.getId(), typeOf(e), e.getTitle(), e.getDescription(), e.getStartAt(), e.getEndAt(),
                    e.getStatus(), e.getBasePrice(), e.getCurrency(),
                    VenueDto.from(e.getVenue()), CategoryDto.from(e.getCategory()),
                    new OrganizerDto(o.getId(), o.getFirstName(), o.getLastName()),
                    concert != null ? concert.getArtist() : null,
                    concert != null ? concert.getGenre() : null,
                    conference != null ? conference.getSpeakers() : null,
                    conference != null ? conference.getAgenda() : null,
                    e.getTicketTypes().stream().map(t -> TicketTypeDto.from(t, rate)).toList(),
                    stats != null ? Math.round(stats.getAverage() * 10) / 10.0 : null,
                    stats != null ? stats.getCount() : 0,
                    ConvertedPrice.of(e.getBasePrice(), rate));
        }
    }

    public static EventType typeOf(Event e) {
        return e instanceof Concert ? EventType.CONCERT : EventType.CONFERENCE;
    }
}
