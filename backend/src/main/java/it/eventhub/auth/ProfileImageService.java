package it.eventhub.auth;

import it.eventhub.auth.AuthDtos.UserDto;
import it.eventhub.domain.User;
import it.eventhub.domain.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

/** Saves, serves and deletes profile images under {@code <app.upload-dir>/profile-images/}. */
@Service
public class ProfileImageService {

    /** Allowed content types and the file extension we use for each. */
    private static final Map<String, String> EXTENSIONS =
            Map.of("image/jpeg", "jpg", "image/png", "png", "image/webp", "webp");

    public record Image(byte[] bytes, String contentType) {
    }

    private final UserService userService;
    private final UserRepository users;
    private final Path uploadDir;
    private final long maxBytes;

    public ProfileImageService(UserService userService, UserRepository users,
                               @Value("${app.upload-dir}") String uploadDir,
                               @Value("${spring.servlet.multipart.max-file-size}") DataSize maxSize) {
        this.userService = userService;
        this.users = users;
        this.uploadDir = Path.of(uploadDir).toAbsolutePath().normalize();
        this.maxBytes = maxSize.toBytes();
    }

    @Transactional
    public UserDto upload(String email, MultipartFile file) throws IOException {
        // Tomcat already rejects bigger requests (spring.servlet.multipart.*); this check is the second line.
        if (file.getSize() > maxBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "File too large (max " + maxBytes + " bytes)");
        }
        if (!EXTENSIONS.containsKey(file.getContentType())) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Only JPEG, PNG or WEBP images");
        }
        // The Content-Type header is written by the client and can lie: trust only the first bytes of the file.
        byte[] bytes = file.getBytes();
        String type = detectType(bytes);
        if (type == null) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "File content is not a JPEG, PNG or WEBP image");
        }

        User u = userService.getByEmail(email);
        // Name built by us, never from the client's filename: no "../" tricks, no overwriting other users' files.
        String relative = "profile-images/" + u.getId() + "-" + UUID.randomUUID() + "." + EXTENSIONS.get(type);
        Path target = uploadDir.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes);

        String old = u.getProfileImagePath();
        u.setProfileImagePath(relative);
        if (old != null) {
            Files.deleteIfExists(uploadDir.resolve(old));
        }
        return UserDto.from(u);
    }

    @Transactional(readOnly = true)
    public Image load(Long userId) throws IOException {
        String relative = users.findById(userId).map(User::getProfileImagePath).orElse(null);
        Path file = relative == null ? null : uploadDir.resolve(relative);
        if (file == null || !Files.exists(file)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Image not found");
        }
        byte[] bytes = Files.readAllBytes(file);
        // Only files that passed detectType at upload are on disk, so the same check gives the Content-Type.
        return new Image(bytes, detectType(bytes));
    }

    @Transactional
    public UserDto delete(String email) throws IOException {
        User u = userService.getByEmail(email);
        if (u.getProfileImagePath() != null) {
            Files.deleteIfExists(uploadDir.resolve(u.getProfileImagePath()));
            u.setProfileImagePath(null);
        }
        return UserDto.from(u);
    }

    /** Recognizes the image type from its "magic bytes" (file signature). Returns null if unknown. */
    static String detectType(byte[] b) {
        if (startsWith(b, 0, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (startsWith(b, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        // WEBP: "RIFF" + 4 bytes of size + "WEBP"
        if (startsWith(b, 0, 'R', 'I', 'F', 'F') && startsWith(b, 8, 'W', 'E', 'B', 'P')) {
            return "image/webp";
        }
        return null;
    }

    private static boolean startsWith(byte[] b, int offset, int... signature) {
        if (b.length < offset + signature.length) {
            return false;
        }
        for (int i = 0; i < signature.length; i++) {
            if ((b[offset + i] & 0xFF) != signature[i]) {
                return false;
            }
        }
        return true;
    }
}
