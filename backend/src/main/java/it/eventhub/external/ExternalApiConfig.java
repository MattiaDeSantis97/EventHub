package it.eventhub.external;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;

/**
 * Timeouts shared by the three API clients. Without them a slow external server would keep
 * one of our request threads busy for as long as it likes.
 * connect = time to open the TCP connection, read = max wait for the response data.
 */
@Configuration
public class ExternalApiConfig {

    @Bean
    ClientHttpRequestFactory externalRequestFactory(@Value("${app.external.connect-timeout}") Duration connectTimeout,
                                                    @Value("${app.external.read-timeout}") Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        return factory;
    }
}
