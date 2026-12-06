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

    // Password rules shared by register and change-password.
    // BCrypt only uses the first 72 bytes, so longer passwords are rejected.
    static final String PASSWORD_REGEX = "^(?=.*[A-Za-z])(?=.*\\d).*$";
    static final String PASSWORD_MESSAGE = "must contain at least one letter and one digit";

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 255) String email,
            @NotBlank @Size(min = 8, max = 72) @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE)
            String password,
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @Size(max = 30) String phone,
            @Past LocalDate birthDate,
            @Size(max = 100) String city,
            @Size(max = 2000) String bio) {
    }

    /** Full replacement of the editable profile fields (PUT): optional fields sent as null are cleared. */
    public record UpdateProfileRequest(
            @NotBlank @Size(max = 100) String firstName,
            @NotBlank @Size(max = 100) String lastName,
            @Size(max = 30) String phone,
            @Past LocalDate birthDate,
            @Size(max = 100) String city,
            @Size(max = 2000) String bio) {
    }

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Size(min = 8, max = 72) @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE)
            String newPassword) {
    }

    public record LoginRequest(@NotBlank String email, @NotBlank String password) {
    }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {
    }

    public record SetRolesRequest(@NotEmpty Set<Role.Name> roles) {
    }

    public record UserDto(Long id, String email, String firstName, String lastName, String phone,
                          LocalDate birthDate, String city, String bio, String profileImageUrl,
                          Instant registeredAt, boolean enabled, Set<Role.Name> roles) {

        public static UserDto from(User u) {
            return new UserDto(u.getId(), u.getEmail(), u.getFirstName(), u.getLastName(), u.getPhone(),
                    u.getBirthDate(), u.getCity(), u.getBio(),
                    // The file path on disk stays internal: the client only gets the URL that serves the image.
                    u.getProfileImagePath() == null ? null : "/api/users/" + u.getId() + "/image",
                    u.getRegisteredAt(),
                    u.isEnabled(), u.getRoles().stream().map(Role::getName).collect(Collectors.toSet()));
        }
    }
}
