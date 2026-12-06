package it.eventhub.external;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Daily weather forecast from Open-Meteo (no API key). Dates are UTC days: we send timezone=UTC and
 * the event date is computed in UTC too, so both sides agree.
 */
@Component
public class OpenMeteoClient {

    public record DailyForecast(LocalDate date, Double tempMax, Double tempMin, Integer precipitationProbability,
                                Integer weatherCode) {
    }

    /** Response: {"daily": {"time": ["2026-12-10"], "weather_code": [45], ...}}, one array element per day. */
    record Response(Daily daily) {
    }

    record Daily(List<LocalDate> time,
                 @JsonProperty("weather_code") List<Integer> weatherCode,
                 @JsonProperty("temperature_2m_max") List<Double> tempMax,
                 @JsonProperty("temperature_2m_min") List<Double> tempMin,
                 @JsonProperty("precipitation_probability_max") List<Integer> precipitationProbability) {
    }

    private static final String SERVICE = "Weather service";
    private static final String DAILY = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max";

    private final RestClient http;
    private final int forecastDays;
    private final ExpiringCache<String, DailyForecast> cache = new ExpiringCache<>(Duration.ofMinutes(30));

    public OpenMeteoClient(RestClient.Builder builder, ClientHttpRequestFactory externalRequestFactory,
                           @Value("${app.external.open-meteo.base-url}") String baseUrl,
                           @Value("${app.external.open-meteo.forecast-days}") int forecastDays) {
        this.http = builder.requestFactory(externalRequestFactory).baseUrl(baseUrl).build();
        this.forecastDays = forecastDays;
    }

    /** Open-Meteo forecasts today + the next (forecastDays - 1) days. Outside that there is nothing to ask. */
    public boolean isInForecastWindow(LocalDate date) {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        return !date.isBefore(today) && date.isBefore(today.plusDays(forecastDays));
    }

    /** Cached 30 minutes per (lat, lng, date): forecasts change slowly and the event page is read often. */
    public DailyForecast forecast(double latitude, double longitude, LocalDate date) {
        return cache.get(latitude + "," + longitude + "," + date, () -> fetch(latitude, longitude, date));
    }

    private DailyForecast fetch(double latitude, double longitude, LocalDate date) {
        Response r;
        try {
            r = http.get()
                    .uri("/v1/forecast?latitude={lat}&longitude={lng}&daily={daily}&timezone=UTC"
                            + "&start_date={date}&end_date={date}", latitude, longitude, DAILY, date, date)
                    .retrieve()
                    .body(Response.class);
        } catch (RestClientException e) {
            throw new ExternalServiceException(SERVICE, e);
        }
        Daily d = r == null ? null : r.daily();
        if (d == null || d.time() == null || d.time().isEmpty() || d.weatherCode() == null || d.tempMax() == null
                || d.tempMin() == null || d.precipitationProbability() == null) {
            throw new ExternalServiceException(SERVICE, "unexpected response");
        }
        return new DailyForecast(d.time().get(0), d.tempMax().get(0), d.tempMin().get(0),
                d.precipitationProbability().get(0), d.weatherCode().get(0));
    }

    /** WMO weather interpretation codes (table in the Open-Meteo docs) -> short English text. */
    public static String describe(Integer code) {
        if (code == null) {
            return "Unknown";
        }
        return switch (code) {
            case 0 -> "Clear sky";
            case 1 -> "Mainly clear";
            case 2 -> "Partly cloudy";
            case 3 -> "Overcast";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 56, 57 -> "Freezing drizzle";
            case 61, 63, 65 -> "Rain";
            case 66, 67 -> "Freezing rain";
            case 71, 73, 75 -> "Snow";
            case 77 -> "Snow grains";
            case 80, 81, 82 -> "Rain showers";
            case 85, 86 -> "Snow showers";
            case 95 -> "Thunderstorm";
            case 96, 99 -> "Thunderstorm with hail";
            default -> "Unknown";
        };
    }

    /** Used by tests so each test starts with an empty cache. */
    public void clearCache() {
        cache.clear();
    }
}
