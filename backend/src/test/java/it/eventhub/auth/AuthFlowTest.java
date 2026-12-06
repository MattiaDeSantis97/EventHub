package it.eventhub.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import it.eventhub.domain.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Real Postgres; each test runs in a transaction that is rolled back.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserService userService;

    private ResultActions register(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of(
                        "email", email, "password", password, "firstName", "Anna", "lastName", "Bianchi"))));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password))));
    }

    private String token(String email, String password) throws Exception {
        String body = login(email, password).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("accessToken").asText();
    }

    @Test
    void registerCreatesUserWithRoleUserAndNoPassword() throws Exception {
        register("Anna.Test@EventHub.it", "secret123")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.email").value("anna.test@eventhub.it"))
                .andExpect(jsonPath("$.roles[0]").value("USER"))
                .andExpect(jsonPath("$.registeredAt").exists())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void duplicateEmailIs409() throws Exception {
        register("dup@eventhub.it", "secret123").andExpect(status().isCreated());
        register("dup@eventhub.it", "secret123")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.path").value("/api/auth/register"));
    }

    @Test
    void invalidPayloadIs400WithFieldDetails() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"onlyletters\",\"firstName\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.details.email").exists())
                .andExpect(jsonPath("$.details.password").exists())
                .andExpect(jsonPath("$.details.firstName").exists())
                .andExpect(jsonPath("$.details.lastName").exists());
    }

    @Test
    void loginReturnsTokenAndBadCredentialsAre401() throws Exception {
        register("login@eventhub.it", "secret123").andExpect(status().isCreated());
        login("login@eventhub.it", "secret123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isString())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").isNumber());
        login("login@eventhub.it", "wrong-pass1")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        login("nobody@eventhub.it", "secret123").andExpect(status().isUnauthorized());
    }

    @Test
    void meRequiresValidToken() throws Exception {
        mvc.perform(get("/api/users/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/api/users/me"));
        mvc.perform(get("/api/users/me").header("Authorization", "Bearer garbage"))
                .andExpect(status().isUnauthorized());

        register("me@eventhub.it", "secret123").andExpect(status().isCreated());
        mvc.perform(get("/api/users/me").header("Authorization", token("me@eventhub.it", "secret123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("me@eventhub.it"));
    }

    @Test
    void adminEndpointsAreAdminOnly() throws Exception {
        register("plain@eventhub.it", "secret123").andExpect(status().isCreated());
        userService.createIfAbsent("boss@eventhub.it", "secret123", "Boss", "Admin", Set.of(Role.Name.ADMIN));
        String userToken = token("plain@eventhub.it", "secret123");
        String adminToken = token("boss@eventhub.it", "secret123");

        mvc.perform(get("/api/admin/users").header("Authorization", userToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
        mvc.perform(get("/api/admin/users").header("Authorization", adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page.totalElements").isNumber());

        long plainId = json.readTree(mvc.perform(get("/api/users/me").header("Authorization", userToken))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        String body = "{\"roles\":[\"USER\",\"ORGANIZER\"]}";
        mvc.perform(put("/api/admin/users/" + plainId + "/roles").header("Authorization", userToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/users/" + plainId + "/roles").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(2));
        mvc.perform(put("/api/admin/users/999999999/roles").header("Authorization", adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("User not found"));
    }
}
