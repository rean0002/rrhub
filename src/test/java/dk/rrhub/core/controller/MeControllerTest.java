package dk.rrhub.core.controller;

import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.core.service.CurrentHousehold;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Adgang til /api/me: uden token 401, ikke-medlem 403, medlem 200. Kræver ingen database.
 * Alle id'er og nøgler er opdigtede.
 */
@WebMvcTest({MeController.class, ClerkConfigController.class})
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class MeControllerTest {

    private static final String MEMBER = "user_test1";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private CurrentHousehold currentHousehold;

    // Erstatter Clerks rigtige tjek af tokenets underskrift (som ville hente nøgler fra internettet)
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        when(currentHousehold.currentUser()).thenReturn(new AppUser(new Household("Testhusstand"), MEMBER, "A"));
        when(jwtDecoder.decode(anyString())).thenThrow(new BadJwtException("ugyldigt token"));
    }

    /** Et token for brugeren med de roller, appens egen konverter giver. */
    private RequestPostProcessor tokenFor(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void ugyldigtTokenGiver401() throws Exception {
        mvc.perform(get("/api/me").header("Authorization", "Bearer opdigtet.token.her"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        mvc.perform(get("/api/me").with(tokenFor("user_fremmed"))).andExpect(status().isForbidden());
    }

    @Test
    void medlemFårSineInitialerOgHusstanden() throws Exception {
        mvc.perform(get("/api/me").with(tokenFor(MEMBER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.initials").value("A"))
                .andExpect(jsonPath("$.householdName").value("Testhusstand"))
                .andExpect(jsonPath("$.defaultPersons").value(2))
                // Hverken Clerk-id eller e-mail sendes med
                .andExpect(content().string(not(containsString(MEMBER))))
                .andExpect(jsonPath("$.email").doesNotExist());
    }

    @Test
    void gyldigtTokenGårGennemAppensKonverter() throws Exception {
        // Hele vejen: Authorization-header -> JwtDecoder -> HouseholdMemberConverter -> rolle
        Jwt member = Jwt.withTokenValue("medlem").header("alg", "RS256").subject(MEMBER)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        Jwt stranger = Jwt.withTokenValue("fremmed").header("alg", "RS256").subject("user_fremmed")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        doReturn(member).when(jwtDecoder).decode("medlem");
        doReturn(stranger).when(jwtDecoder).decode("fremmed");

        mvc.perform(get("/api/me").header("Authorization", "Bearer medlem")).andExpect(status().isOk());
        mvc.perform(get("/api/me").header("Authorization", "Bearer fremmed")).andExpect(status().isForbidden());
    }

    @Test
    void clerkConfigSvarerUdenLogin() throws Exception {
        mvc.perform(get("/api/clerk-config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publishableKey").value("pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ"));
    }
}
