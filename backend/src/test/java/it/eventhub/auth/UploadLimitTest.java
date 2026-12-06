package it.eventhub.auth;

import com.fasterxml.jackson.databind.JsonNode;
import it.eventhub.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

// Real Tomcat (MockMvc skips multipart parsing): checks that spring.servlet.multipart.max-file-size
// blocks the upload before our code runs, and that the client still gets a standard ApiError.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UploadLimitTest {

    @Autowired TestRestTemplate http;
    @Autowired UserService userService;

    @Test
    void fileOverMaxSizeIs413FromTomcat() {
        userService.createIfAbsent("limit@eventhub.it", "secret123", "Limit", "Test", Set.of(Role.Name.USER));
        String token = http.postForObject("/api/auth/login",
                Map.of("email", "limit@eventhub.it", "password", "secret123"), JsonNode.class).get("accessToken").asText();

        // 2.5MB: over the 2MB file limit, under the 3MB request limit.
        ByteArrayResource file = new ByteArrayResource(new byte[2_500_000]) {
            @Override
            public String getFilename() {
                return "big.png";
            }
        };
        LinkedMultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", file);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);

        ResponseEntity<JsonNode> res = http.postForEntity("/api/users/me/image", new HttpEntity<>(form, headers), JsonNode.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(res.getBody().get("status").asInt()).isEqualTo(413);
        assertThat(res.getBody().get("path").asText()).isEqualTo("/api/users/me/image");
        // Spring's message, not the one in ProfileImageService: the request never reached our code.
        assertThat(res.getBody().get("message").asText()).isEqualTo("Maximum upload size exceeded");
    }
}
