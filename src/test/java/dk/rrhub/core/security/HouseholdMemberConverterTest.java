package dk.rrhub.core.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kun brugere på medlemslisten får rollen MEMBER. Id'erne er opdigtede. */
class HouseholdMemberConverterTest {

    private final HouseholdMemberConverter converter =
            new HouseholdMemberConverter(new HouseholdMembers("user_test1:A,user_test2:B"));

    private static Jwt token(String subject) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60));
        if (subject != null) builder.subject(subject);
        return builder.build();
    }

    @Test
    void medlemFårRollenMember() {
        AbstractAuthenticationToken auth = converter.convert(token("user_test2"));
        assertEquals("ROLE_MEMBER", auth.getAuthorities().iterator().next().getAuthority());
        assertEquals("user_test2", auth.getName());
    }

    @Test
    void ikkeMedlemFårIngenRolle() {
        assertTrue(converter.convert(token("user_fremmed")).getAuthorities().isEmpty());
    }

    @Test
    void tokenUdenSubFårIngenRolle() {
        assertTrue(converter.authorities(token(null)).isEmpty());
    }

    @Test
    void tomListeGiverIngenAdgang() {
        assertTrue(new HouseholdMemberConverter(new HouseholdMembers("")).convert(token("user_test1")).getAuthorities().isEmpty());
    }
}
