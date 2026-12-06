package it.eventhub.auth;

import it.eventhub.domain.Role;
import it.eventhub.domain.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 255) String email,
            // BCrypt only uses the first 72 bytes, so longer passwords are rejected.
            @NotBlank @Size(min = 8, max = 72)
            @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).*$", message = "must contain at least one letter and one digit")
            String password,
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @Size(max = 30) String phone,
            @Past LocalDate birthDate,
            @Size(max = 100) String city,
            @Size(max = 2000) String bio) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {
    }

    public record SetRolesRequest(@NotEmpty Set<Role.Name> roles) {
    }

    public record UserDto(Long id, String email, String firstName, String lastName, String phone,
                          LocalDate birthDate, String city, String bio, String profileImagePath,
                          Instant registeredAt, boolean enabled, Set<Role.Name> roles) {

        public static UserDto from(User u) {
            return new UserDto(u.getId(), u.getEmail(), u.getFirstName(), u.getLastName(), u.getPhone(),
                    u.getBirthDate(), u.getCity(), u.getBio(), u.getProfileImagePath(), u.getRegisteredAt(),
                    u.isEnabled(), u.getRoles().stream().map(Role::getName).collect(Collectors.toSet()));
        }
    }
}
