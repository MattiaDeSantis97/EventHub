package it.eventhub.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eventhub.common.ApiError;
import it.eventhub.domain.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtService jwtService, UserRepository users,
                                            ObjectMapper mapper) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**", "/actuator/health", "/error").permitAll()
                        // Rules are checked in order: "mine" must stay private, so it comes before "/api/events/*".
                        .requestMatchers(HttpMethod.GET, "/api/events/mine").authenticated()
                        // Public catalog. DRAFT/CANCELLED events are hidden in EventService, not here.
                        // "/api/events/*" also covers /api/events/trending (public statistic).
                        .requestMatchers(HttpMethod.GET, "/api/categories", "/api/venues", "/api/venues/*",
                                "/api/events", "/api/events/*", "/api/events/*/reviews", "/api/events/*/weather",
                                "/api/stats/**").permitAll()
                        // GraphQL: open at HTTP level (the JWT filter still authenticates a valid token);
                        // each protected field has its own @PreAuthorize in GraphQlController.
                        // /graphiql is only a static page that sends requests to /graphql.
                        .requestMatchers(HttpMethod.POST, "/graphql").permitAll()
                        .requestMatchers(HttpMethod.GET, "/graphiql", "/graphiql/**").permitAll()
                        // Statistics by role. /api/events/*/stats needs a token (default rule below) and the
                        // owner-or-ADMIN check in StatsService.
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/organizer/**").hasAnyRole("ORGANIZER", "ADMIN")
                        // Everything else needs a token: orders, tickets, writing reviews, and the organizer
                        // endpoints /api/events/*/orders and /sales (role and ownership checked in the code).
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                write(mapper, req, res, HttpStatus.UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((req, res, ex) ->
                                write(mapper, req, res, HttpStatus.FORBIDDEN, "Access denied")))
                .addFilterBefore(new JwtAuthFilter(jwtService, users), UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    private static void write(ObjectMapper mapper, HttpServletRequest req, HttpServletResponse res,
                              HttpStatus status, String message) throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(), ApiError.of(status, message, req.getRequestURI()));
    }
}
