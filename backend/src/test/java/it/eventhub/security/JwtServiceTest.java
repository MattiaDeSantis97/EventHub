package it.eventhub.security;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void rejectsShortSecret() {
        assertThatThrownBy(() -> new JwtService("too-short", 1000)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void roundTripsClaimsAndRejectsForeignSignature() {
        String token = new JwtService(SECRET, 60_000).createToken("a@b.it", List.of("USER"));
        var claims = new JwtService(SECRET, 60_000).parse(token);
        assertThat(claims.getSubject()).isEqualTo("a@b.it");
        assertThat(claims.get(JwtService.ROLES_CLAIM, List.class)).containsExactly("USER");

        JwtService other = new JwtService(SECRET.replace('0', 'x'), 60_000);
        assertThatThrownBy(() -> other.parse(token)).isInstanceOf(JwtException.class);
    }
}
