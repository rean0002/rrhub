package dk.rrhub.core.web;

import dk.rrhub.core.controller.HealthController;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** PWA-skallen (trin 12) kan hentes uden login med de rigtige headers, mens data stadig kræver login. */
@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, HouseholdMembers.class, PwaWebConfig.class})
class PwaWebConfigTest {

    @Autowired
    private MockMvc mvc;

    // Tokens tjekkes ikke i disse tests
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void manifestetErOffentligtOgHarDenRigtigeType() throws Exception {
        mvc.perform(get("/manifest.webmanifest"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("application/manifest+json")))
                .andExpect(jsonPath("$.name").value("RRhub"))
                .andExpect(jsonPath("$.start_url").value("/"))
                .andExpect(jsonPath("$.scope").value("/"))
                .andExpect(jsonPath("$.display").value("standalone"))
                .andExpect(jsonPath("$.icons.length()").value(3));
    }

    @Test
    void serviceWorkerenErOffentligOgCachesIkkeHårdt() throws Exception {
        mvc.perform(get("/sw.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("text/javascript")))
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(content().string(containsString("CACHE_NAME")));
    }

    @Test
    void ikonerneOgOfflineSidenErOffentlige() throws Exception {
        mvc.perform(get("/icons/icon-192.png")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/png"));
        mvc.perform(get("/icons/icon-512.png")).andExpect(status().isOk());
        mvc.perform(get("/icons/icon-maskable-512.png")).andExpect(status().isOk());
        mvc.perform(get("/icons/apple-touch-icon.png")).andExpect(status().isOk());
        mvc.perform(get("/icons/favicon-32.png")).andExpect(status().isOk());
        mvc.perform(get("/favicon.ico")).andExpect(status().isOk());
        mvc.perform(get("/js/pwa.js")).andExpect(status().isOk());
        mvc.perform(get("/offline.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Du er offline")));
    }

    @Test
    void apietKræverStadigLogin() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes/1/image")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/weeks/2026-11-09/shopping-list")).andExpect(status().isUnauthorized());
    }

    @Test
    void apietFårStadigSpringSecuritysNoStore() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")));
        mvc.perform(get("/api/me"))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }
}
