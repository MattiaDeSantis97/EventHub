package it.eventhub.auth;

import it.eventhub.auth.AuthDtos.ChangePasswordRequest;
import it.eventhub.auth.AuthDtos.RegisterRequest;
import it.eventhub.auth.AuthDtos.UpdateProfileRequest;
import it.eventhub.auth.AuthDtos.TokenResponse;
import it.eventhub.auth.AuthDtos.UserDto;
import it.eventhub.domain.Role;
import it.eventhub.domain.RoleRepository;
import it.eventhub.domain.User;
import it.eventhub.domain.UserRepository;
import it.eventhub.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UserService {

    /** BCrypt hash (cost 10, same as the real ones) of a random password nobody knows. Used only for timing. */
    private static final String DUMMY_HASH = "$2a$10$R0dnenkJZGl5CS8Np//MPeOTSsRmfN.Gt8zV04ozb4WGb2yxbW6du";

    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Transactional
    public UserDto register(RegisterRequest req) {
        String email = normalize(req.email());
        if (users.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email already registered");
        }
        User u = new User();
        u.setEmail(email);
        u.setPasswordHash(passwordEncoder.encode(req.password()));
        u.setFirstName(req.firstName().trim());
        u.setLastName(req.lastName().trim());
        u.setPhone(req.phone());
        u.setBirthDate(req.birthDate());
        u.setCity(req.city());
        u.setBio(req.bio());
        u.setRegisteredAt(Instant.now());
        u.setRoles(new HashSet<>(roles.findByNameIn(Set.of(Role.Name.USER))));
        return UserDto.from(users.save(u));
    }

    /** Creates a user with the given roles if the email is free. Returns false if it already existed. */
    @Transactional
    public boolean createIfAbsent(String email, String password, String firstName, String lastName,
                                  Set<Role.Name> roleNames) {
        String normalized = normalize(email);
        if (users.existsByEmail(normalized)) {
            return false;
        }
        User u = new User();
        u.setEmail(normalized);
        u.setPasswordHash(passwordEncoder.encode(password));
        u.setFirstName(firstName);
        u.setLastName(lastName);
        u.setRegisteredAt(Instant.now());
        u.setRoles(new HashSet<>(roles.findByNameIn(roleNames)));
        users.save(u);
        return true;
    }

    @Transactional(readOnly = true)
    public TokenResponse login(String email, String password) {
        User u = users.findByEmail(normalize(email)).orElse(null);
        // Always run BCrypt, even for unknown emails, so the response time does not reveal
        // whether an email is registered.
        boolean passwordOk = passwordEncoder.matches(password, u != null ? u.getPasswordHash() : DUMMY_HASH);
        if (u == null || !passwordOk || !u.isEnabled()) {
            throw new BadCredentialsException("Invalid email or password");
        }
        List<String> roleNames = u.getRoles().stream().map(r -> r.getName().name()).toList();
        String token = jwtService.createToken(u.getEmail(), roleNames);
        return new TokenResponse(token, "Bearer", jwtService.getExpirationMs() / 1000);
    }

    @Transactional(readOnly = true)
    public UserDto findByEmail(String email) {
        return UserDto.from(getByEmail(email));
    }

    /** Updates the profile fields only. Email and password have their own rules and are not touched here. */
    @Transactional
    public UserDto updateProfile(String email, UpdateProfileRequest req) {
        User u = getByEmail(email);
        u.setFirstName(req.firstName().trim());
        u.setLastName(req.lastName().trim());
        u.setPhone(req.phone());
        u.setBirthDate(req.birthDate());
        u.setCity(req.city());
        u.setBio(req.bio());
        return UserDto.from(u);
    }

    /**
     * Wrong current password -> 400, not 401: the token is valid (the user IS authenticated),
     * and a 401 would make a frontend think the session expired and log the user out.
     */
    @Transactional
    public void changePassword(String email, ChangePasswordRequest req) {
        User u = getByEmail(email);
        if (!passwordEncoder.matches(req.currentPassword(), u.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password is wrong");
        }
        u.setPasswordHash(passwordEncoder.encode(req.newPassword()));
    }

    public User getByEmail(String email) {
        return users.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }

    @Transactional(readOnly = true)
    public Page<UserDto> list(Pageable pageable) {
        return users.findAll(pageable).map(UserDto::from);
    }

    @Transactional
    public UserDto setRoles(Long id, Set<Role.Name> roleNames, String currentAdminEmail) {
        User u = users.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
        // An admin cannot remove ADMIN from himself. This also protects the last admin: only an admin
        // can call this endpoint, so if the target is another admin there are at least two of them.
        if (u.getEmail().equals(currentAdminEmail) && !roleNames.contains(Role.Name.ADMIN)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You cannot remove your own ADMIN role");
        }
        u.setRoles(new HashSet<>(roles.findByNameIn(roleNames)));
        return UserDto.from(u);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
