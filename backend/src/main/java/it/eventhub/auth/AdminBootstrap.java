package it.eventhub.auth;

import it.eventhub.domain.Role;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.EnumSet;

/** Creates the first ADMIN from ADMIN_EMAIL / ADMIN_PASSWORD if both are set and the email is free. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminBootstrap implements ApplicationRunner {

    private final UserService userService;

    @Value("${app.admin.email:}")
    private String email;

    @Value("${app.admin.password:}")
    private String password;

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        if (userService.createIfAbsent(email, password, "Admin", "EventHub", EnumSet.of(Role.Name.ADMIN))) {
            log.info("Admin user created: {}", email);
        }
    }
}
