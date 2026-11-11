package dk.rrhub.core.controller;

import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Health-endpointet og siderne svarer uden login, og resten af /api kræver login. Kræver ingen database. */
@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, HouseholdMembers.class})
class HealthControllerTest {

    @Autowired
    private MockMvc mvc;

    // Tokens tjekkes ikke i disse tests
    @MockitoBean
    private JwtDecoder jwtDecoder;

    @Test
    void healthSvarerOkUdenLogin() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void siderneKanHentesUdenLogin() throws Exception {
        mvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("RRhub")));
        mvc.perform(get("/login.html")).andExpect(status().isOk());
        mvc.perform(get("/js/clerk.js")).andExpect(status().isOk());
        mvc.perform(get("/css/app.css")).andExpect(status().isOk());
    }

    @Test
    void opskriftssiderneKanHentesUdenLogin() throws Exception {
        mvc.perform(get("/opskrifter.html")).andExpect(status().isOk());
        mvc.perform(get("/opskrift.html")).andExpect(status().isOk());
        mvc.perform(get("/js/amount.js")).andExpect(status().isOk());
        mvc.perform(get("/js/opskrift.js")).andExpect(status().isOk());
        mvc.perform(get("/opskrift-formular.html")).andExpect(status().isOk());
        mvc.perform(get("/js/opskrift-formular.js")).andExpect(status().isOk());
        mvc.perform(get("/js/recipe-text.js")).andExpect(status().isOk());
        mvc.perform(get("/js/recipe-image.js")).andExpect(status().isOk());
        mvc.perform(get("/js/recipe-steps.js")).andExpect(status().isOk());
        mvc.perform(get("/js/cook-mode.js")).andExpect(status().isOk());
    }

    @Test
    void ugeplanenKanHentesUdenLogin() throws Exception {
        mvc.perform(get("/ugeplan.html")).andExpect(status().isOk());
        mvc.perform(get("/js/ugeplan.js")).andExpect(status().isOk());
        mvc.perform(get("/js/week-plan.js")).andExpect(status().isOk());
        mvc.perform(get("/fonts/newsreader-latin.woff2")).andExpect(status().isOk());
        mvc.perform(get("/fonts/newsreader-italic-latin.woff2")).andExpect(status().isOk());
    }

    @Test
    void indkøbslistenKanHentesUdenLoginMenIkkeDensData() throws Exception {
        mvc.perform(get("/indkoebsliste.html")).andExpect(status().isOk());
        mvc.perform(get("/js/indkoebsliste.js")).andExpect(status().isOk());
        mvc.perform(get("/js/shopping-list.js")).andExpect(status().isOk());
        mvc.perform(get("/api/weeks/2026-11-09/shopping-list")).andExpect(status().isUnauthorized());
    }

    @Test
    void formularensDataKræverLogin() throws Exception {
        mvc.perform(post("/api/recipes/parse")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/recipes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/items")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/departments")).andExpect(status().isUnauthorized());
    }

    @Test
    void opskrifternesDataKræverLogin() throws Exception {
        mvc.perform(get("/api/recipes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes/1/image")).andExpect(status().isUnauthorized());
    }

    @Test
    void restenAfApiKræverLogin() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/health")).andExpect(status().isUnauthorized());
    }

    @Test
    void ukendteAdresserUdenForApiAfvises() throws Exception {
        mvc.perform(get("/admin")).andExpect(status().isUnauthorized());
    }
}
