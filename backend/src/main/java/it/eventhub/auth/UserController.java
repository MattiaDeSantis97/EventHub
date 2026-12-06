package it.eventhub.auth;

import it.eventhub.auth.AuthDtos.ChangePasswordRequest;
import it.eventhub.auth.AuthDtos.SetRolesRequest;
import it.eventhub.auth.AuthDtos.UpdateProfileRequest;
import it.eventhub.auth.AuthDtos.UserDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final ProfileImageService profileImages;

    @GetMapping("/api/users/me")
    public UserDto me(@AuthenticationPrincipal String email) {
        return userService.findByEmail(email);
    }

    @PutMapping("/api/users/me")
    public UserDto updateProfile(@AuthenticationPrincipal String email, @Valid @RequestBody UpdateProfileRequest req) {
        return userService.updateProfile(email, req);
    }

    @PutMapping("/api/users/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal String email, @Valid @RequestBody ChangePasswordRequest req) {
        userService.changePassword(email, req);
    }

    @PostMapping(value = "/api/users/me/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UserDto uploadImage(@AuthenticationPrincipal String email, @RequestParam("file") MultipartFile file)
            throws IOException {
        return profileImages.upload(email, file);
    }

    @DeleteMapping("/api/users/me/image")
    public UserDto deleteImage(@AuthenticationPrincipal String email) throws IOException {
        return profileImages.delete(email);
    }

    // Any logged-in user can see any profile image (default rule in SecurityConfig: authenticated).
    @GetMapping("/api/users/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable Long id) throws IOException {
        ProfileImageService.Image img = profileImages.load(id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(img.contentType())).body(img.bytes());
    }

    @GetMapping("/api/admin/users")
    @PreAuthorize("hasRole('ADMIN')")
    public Page<UserDto> list(@PageableDefault(size = 20, sort = "id", direction = Sort.Direction.ASC) Pageable pageable) {
        return userService.list(pageable);
    }

    @PutMapping("/api/admin/users/{id}/roles")
    @PreAuthorize("hasRole('ADMIN')")
    public UserDto setRoles(@PathVariable Long id, @Valid @RequestBody SetRolesRequest req,
                            @AuthenticationPrincipal String email) {
        return userService.setRoles(id, req.roles(), email);
    }
}
