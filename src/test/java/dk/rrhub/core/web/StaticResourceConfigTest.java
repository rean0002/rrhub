package dk.rrhub.core.web;

import dk.rrhub.core.controller.HealthController;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Statiske filer kan gemmes af browseren (CSS/JS med version længe, sider med 304), mens /api aldrig gemmes. */
@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, HouseholdMembers.class, PwaWebConfig.class, StaticResourceConfig.class})
class StaticResourceConfigTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Value("${rrhub.build-version}")
    private String version;

    @Test
    void versionenErSatAfMaven() {
        assertThat(version).matches("\\d{14}");
    }

    @Test
    void cssOgJsMedDenneVersionGemmesEtÅr() throws Exception {
        mvc.perform(get("/v/" + version + "/css/app.css"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("text/css")))
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
        mvc.perform(get("/v/" + version + "/js/ugeplan.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("text/javascript")))
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"))
                .andExpect(content().string(containsString("import ")));
    }

    @Test
    void enAndenVersionFårDeNuværendeFilerUdenLangCache() throws Exception {
        mvc.perform(get("/v/20200101000000/js/clerk.js"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(content().string(containsString("function loadClerk")));
    }

    @Test
    void enFilDerIkkeFindesGiver404() throws Exception {
        mvc.perform(get("/v/" + version + "/js/findes-ikke.js")).andExpect(status().isNotFound());
        mvc.perform(get("/v/20200101000000/js/findes-ikke.js")).andExpect(status().isNotFound());
    }

    @Test
    void kunCssOgJsUnderVersionen() throws Exception {
        // Sider og andre filer har ingen version: /v/... giver ikke adgang til resten af static/
        mvc.perform(get("/v/" + version + "/login.html")).andExpect(status().is4xxClientError());
        mvc.perform(get("/v/" + version + "/fonts/newsreader-latin.woff2")).andExpect(status().is4xxClientError());
    }

    @Test
    void siderneSpørgerServerenHverGangOgFår304() throws Exception {
        var result = mvc.perform(get("/ugeplan.html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(header().exists("Last-Modified"))
                .andReturn();
        mvc.perform(get("/ugeplan.html").header("If-Modified-Since", result.getResponse().getHeader("Last-Modified")))
                .andExpect(status().isNotModified());
        mvc.perform(get("/manifest.webmanifest")).andExpect(header().string("Cache-Control", "no-cache"));
        mvc.perform(get("/css/app.css")).andExpect(header().string("Cache-Control", "no-cache"));
    }

    @Test
    void siderneOgServiceWorkerenHarByggetsVersion() throws Exception {
        mvc.perform(get("/ugeplan.html"))
                .andExpect(content().string(containsString("href=\"/v/" + version + "/css/app.css\"")))
                .andExpect(content().string(containsString("src=\"/v/" + version + "/js/ugeplan.js\"")))
                .andExpect(content().string(not(containsString("@rrhub.build@"))));
        mvc.perform(get("/sw.js"))
                .andExpect(header().string("Cache-Control", "no-cache"))
                .andExpect(content().string(containsString("const BUILD = \"" + version + "\"")));
    }

    @Test
    void fonteOgIkonerGemmes30Dage() throws Exception {
        mvc.perform(get("/fonts/newsreader-latin.woff2"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "max-age=2592000, public"));
        mvc.perform(get("/icons/icon-192.png"))
                .andExpect(header().string("Cache-Control", "max-age=2592000, public"));
    }

    @Test
    void apietGemmesAldrig() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate"));
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-cache, no-store, max-age=0, must-revalidate"));
    }

    @Test
    void versionenMåIkkeVæreTomEllerHaveSkråstreg() {
        assertThatThrownBy(() -> new StaticResourceConfig(" ")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new StaticResourceConfig("a/b")).isInstanceOf(IllegalStateException.class);
    }
}
