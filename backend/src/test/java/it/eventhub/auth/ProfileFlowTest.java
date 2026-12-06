package it.eventhub.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eventhub.domain.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Real Postgres, rolled back after each test. Images go to a temporary folder, not to ./uploads.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProfileFlowTest {

    @TempDir
    static Path uploadDir;

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("app.upload-dir", () -> uploadDir.toString());
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;

    private static final String EMAIL = "profile@eventhub.it";
    private String token;

    @BeforeEach
    void registerAndLogin() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "email", EMAIL, "password", "secret123", "firstName", "Anna", "lastName", "Bianchi"))))
                .andExpect(status().isCreated());
        token = token(EMAIL, "secret123");
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private String token(String email, String password) throws Exception {
        String body = login(email, password).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("accessToken").asText();
    }

    private ResultActions upload(MockMultipartFile file) throws Exception {
        return mvc.perform(multipart("/api/users/me/image").file(file).header("Authorization", token));
    }

    /** A real 1x1 PNG, written by the JDK. */
    private static byte[] png() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", out);
        return out.toByteArray();
    }

    private Path storedFile() {
        return uploadDir.resolve(users.findByEmail(EMAIL).orElseThrow().getProfileImagePath());
    }

    @Test
    void updateProfileChangesFieldsButNotEmail() throws Exception {
        String body = """
                {"firstName":" Maria ","lastName":"Rossi","phone":"+39 333 1234567","birthDate":"1990-05-01",
                 "city":"Torino","bio":"Amo i concerti","email":"hacker@eventhub.it"}""";
        mvc.perform(put("/api/users/me").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.firstName").value("Maria"))
                .andExpect(jsonPath("$.lastName").value("Rossi"))
                .andExpect(jsonPath("$.birthDate").value("1990-05-01"))
                .andExpect(jsonPath("$.city").value("Torino"))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.profileImageUrl").doesNotExist());
    }

    @Test
    void updateProfileValidationIs400() throws Exception {
        mvc.perform(put("/api/users/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\":\"\",\"lastName\":\"Rossi\",\"birthDate\":\"2999-01-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.firstName").exists())
                .andExpect(jsonPath("$.details.birthDate").exists());
    }

    @Test
    void changePasswordThenLoginWithNewOne() throws Exception {
        mvc.perform(put("/api/users/me/password").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"secret123\",\"newPassword\":\"newSecret456\"}"))
                .andExpect(status().isNoContent());
        login(EMAIL, "newSecret456").andExpect(status().isOk());
        login(EMAIL, "secret123").andExpect(status().isUnauthorized());
    }

    @Test
    void changePasswordRejectsWrongCurrentAndWeakNew() throws Exception {
        mvc.perform(put("/api/users/me/password").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong-pass1\",\"newPassword\":\"newSecret456\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is wrong"));
        mvc.perform(put("/api/users/me/password").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"secret123\",\"newPassword\":\"onlyletters\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.newPassword").exists());
        login(EMAIL, "secret123").andExpect(status().isOk());
    }

    @Test
    void uploadPngThenGetItBack() throws Exception {
        byte[] png = png();
        String body = upload(new MockMultipartFile("file", "../../etc/passwd.png", "image/png", png))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImageUrl").isString())
                .andReturn().getResponse().getContentAsString();
        String url = json.readTree(body).get("profileImageUrl").asText();

        Path stored = storedFile();
        assertThat(stored).exists().hasBinaryContent(png);
        // Our own name inside profile-images/, the client's filename is ignored.
        assertThat(stored.getParent()).isEqualTo(uploadDir.resolve("profile-images"));
        assertThat(stored.getFileName().toString()).startsWith(users.findByEmail(EMAIL).orElseThrow().getId() + "-")
                .endsWith(".png");

        mvc.perform(get(url).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(content().bytes(png));
    }

    @Test
    void fakePngIsRejected() throws Exception {
        upload(new MockMultipartFile("file", "a.png", "image/png", "just some text".getBytes()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
        upload(new MockMultipartFile("file", "a.gif", "image/gif", png()))
                .andExpect(status().isUnsupportedMediaType());
        assertThat(users.findByEmail(EMAIL).orElseThrow().getProfileImagePath()).isNull();
    }

    @Test
    void oversizeIsRejected() throws Exception {
        byte[] big = new byte[2 * 1024 * 1024 + 1];
        System.arraycopy(png(), 0, big, 0, 8);
        upload(new MockMultipartFile("file", "big.png", "image/png", big))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.path").value("/api/users/me/image"));
    }

    @Test
    void replaceDeletesOldFileAndDeleteClearsImage() throws Exception {
        upload(new MockMultipartFile("file", "a.png", "image/png", png())).andExpect(status().isOk());
        Path first = storedFile();
        upload(new MockMultipartFile("file", "b.png", "image/png", png())).andExpect(status().isOk());
        Path second = storedFile();
        assertThat(second).exists();
        assertThat(first).isNotEqualTo(second).doesNotExist();

        mvc.perform(delete("/api/users/me/image").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profileImageUrl").doesNotExist());
        assertThat(second).doesNotExist();
        long id = users.findByEmail(EMAIL).orElseThrow().getId();
        mvc.perform(get("/api/users/" + id + "/image").header("Authorization", token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void everythingRequiresLogin() throws Exception {
        mvc.perform(put("/api/users/me").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/users/me/password").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(multipart("/api/users/me/image").file(new MockMultipartFile("file", "a.png", "image/png", png())))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/1/image")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/users/me/image")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }
}
