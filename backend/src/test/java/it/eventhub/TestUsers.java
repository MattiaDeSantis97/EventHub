package it.eventhub;

import it.eventhub.auth.UserService;
import it.eventhub.domain.Role;

import java.util.Set;

/** Test helper: creates a user with the given roles (if absent) and returns its "Bearer ..." header value. */
public final class TestUsers {

    public static final String PASSWORD = "secret123";

    private TestUsers() {
    }

    public static String bearer(UserService users, String email, Role.Name... roles) {
        users.createIfAbsent(email, PASSWORD, "Test", email.substring(0, email.indexOf('@')), Set.of(roles));
        return "Bearer " + users.login(email, PASSWORD).accessToken();
    }
}
