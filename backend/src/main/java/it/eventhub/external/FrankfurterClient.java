package it.eventhub.external;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;

/** Exchange rates from Frankfurter (European Central Bank data, no API key), endpoint /v2/rates. */
@Component
public class FrankfurterClient {

    /** 1 unit of the source currency = "rate" units of "currency", published on "date". */
    public record ExchangeRate(String currency, BigDecimal rate, LocalDate date) {
    }

    /** Response: [{"date":"2026-12-07","base":"EUR","quote":"USD","rate":1.0821}], one row per quote currency. */
    record RateRow(LocalDate date, String base, String quote, BigDecimal rate) {
    }

    private static final String SERVICE = "Exchange rate service";

    private final RestClient http;
    private final ExpiringCache<String, ExchangeRate> cache = new ExpiringCache<>(Duration.ofHours(1));

    public FrankfurterClient(RestClient.Builder builder, ClientHttpRequestFactory externalRequestFactory,
                             @Value("${app.external.frankfurter.base-url}") String baseUrl) {
        this.http = builder.requestFactory(externalRequestFactory).baseUrl(baseUrl).build();
    }

    /**
     * Latest rate from -> to, cached 1 hour (the ECB publishes once per working day).
     * Unknown currency -> 400 for our client. Service problems -> ExternalServiceException.
     */
    public ExchangeRate latest(String from, String to) {
        return cache.get(from + "-" + to, () -> fetch(from, to));
    }

    private ExchangeRate fetch(String from, String to) {
        RateRow[] rows;
        try {
            rows = http.get()
                    .uri("/v2/rates?base={from}&quotes={to}", from, to)
                    .retrieve()
                    .body(RateRow[].class);
        } catch (HttpClientErrorException e) {
            // Frankfurter answers 422 {"message":"invalid currency: XYZ"} (404 on older versions).
            if (e.getStatusCode().value() == 422 || e.getStatusCode().value() == 404) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Currency " + to + " is not supported");
            }
            throw new ExternalServiceException(SERVICE, e);
        } catch (RestClientException e) {
            throw new ExternalServiceException(SERVICE, e);
        }
        if (rows == null || rows.length == 0 || rows[0].rate() == null) {
            throw new ExternalServiceException(SERVICE, "no rate for " + from + " -> " + to);
        }
        return new ExchangeRate(to, rows[0].rate(), rows[0].date());
    }

    /** Used by tests so each test starts with an empty cache. */
    public void clearCache() {
        cache.clear();
    }
}
