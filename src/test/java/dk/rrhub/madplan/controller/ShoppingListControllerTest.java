package dk.rrhub.madplan.controller;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.madplan.dto.ShoppingListDepartmentResponse;
import dk.rrhub.madplan.dto.ShoppingListLineRequest;
import dk.rrhub.madplan.dto.ShoppingListLineResponse;
import dk.rrhub.madplan.dto.ShoppingListResponse;
import dk.rrhub.madplan.model.LineSource;
import dk.rrhub.madplan.model.LineStatus;
import dk.rrhub.madplan.service.ShoppingListService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Indkøbslistens endpoints: adgang, 204 ved uændret revision, validering, statuskoder og svarets form. Servicen er mocket. */
@WebMvcTest(ShoppingListController.class)
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class ShoppingListControllerTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 9);
    private static final String LIST = "/api/weeks/2026-11-09/shopping-list";
    private static final String LINE = "/api/shopping-list-lines/40";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private ShoppingListService service;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private RequestPostProcessor member() {
        return tokenFor("user_test1");
    }

    private RequestPostProcessor tokenFor(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static ShoppingListLineResponse tomater() {
        return new ShoppingListLineResponse(40, LineSource.GENERATED, 30, "Hakkede tomater", "800 g", 2, "dåse",
                "Testgryde, Testsuppe", LineStatus.BOUGHT, false, "A");
    }

    private static ShoppingListResponse list() {
        ShoppingListLineResponse manual = new ShoppingListLineResponse(41, LineSource.MANUAL, null, "Køkkenrulle",
                null, null, null, null, LineStatus.OPEN, false, null);
        return new ShoppingListResponse(MONDAY, 7, List.of(
                new ShoppingListDepartmentResponse(5, "Kolonial", List.of(tomater(), manual))));
    }

    // ---------- Adgang ----------

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(get(LIST)).andExpect(status().isUnauthorized());
        mvc.perform(post(LIST + "/regenerate")).andExpect(status().isUnauthorized());
        mvc.perform(json(post(LIST + "/lines"), "{\"text\":\"Køkkenrulle\"}")).andExpect(status().isUnauthorized());
        mvc.perform(json(patch(LINE), "{\"status\":\"HAVE\"}")).andExpect(status().isUnauthorized());
        mvc.perform(delete(LINE)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        RequestPostProcessor stranger = tokenFor("user_fremmed");
        mvc.perform(get(LIST).with(stranger)).andExpect(status().isForbidden());
        mvc.perform(json(patch(LINE), "{\"status\":\"HAVE\"}").with(stranger)).andExpect(status().isForbidden());
        mvc.perform(delete(LINE).with(stranger)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    // ---------- GET ----------

    @Test
    void listenGrupperetPrAfdelingMedAlleFelter() throws Exception {
        when(service.get(MONDAY, null)).thenReturn(Optional.of(list()));
        mvc.perform(get(LIST).with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weekStart").value("2026-11-09"))
                .andExpect(jsonPath("$.revision").value(7))
                .andExpect(jsonPath("$.departments[0].id").value(5))
                .andExpect(jsonPath("$.departments[0].name").value("Kolonial"))
                .andExpect(jsonPath("$.departments[0].lines[0].id").value(40))
                .andExpect(jsonPath("$.departments[0].lines[0].source").value("GENERATED"))
                .andExpect(jsonPath("$.departments[0].lines[0].itemId").value(30))
                .andExpect(jsonPath("$.departments[0].lines[0].name").value("Hakkede tomater"))
                .andExpect(jsonPath("$.departments[0].lines[0].amountText").value("800 g"))
                .andExpect(jsonPath("$.departments[0].lines[0].packages").value(2))
                .andExpect(jsonPath("$.departments[0].lines[0].packageLabel").value("dåse"))
                .andExpect(jsonPath("$.departments[0].lines[0].recipeNames").value("Testgryde, Testsuppe"))
                .andExpect(jsonPath("$.departments[0].lines[0].status").value("BOUGHT"))
                .andExpect(jsonPath("$.departments[0].lines[0].needsRecheck").value(false))
                .andExpect(jsonPath("$.departments[0].lines[0].updatedBy").value("A"))
                .andExpect(jsonPath("$.departments[0].lines[1].source").value("MANUAL"))
                .andExpect(jsonPath("$.departments[0].lines[1].updatedBy").value((Object) null));
    }

    @Test
    void uændretRevisionGiver204UdenIndhold() throws Exception {
        when(service.get(MONDAY, 7L)).thenReturn(Optional.empty());
        mvc.perform(get(LIST).param("sinceRevision", "7").with(member()))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
    }

    @Test
    void ugyldigRevisionEllerUgeGiver400() throws Exception {
        mvc.perform(get(LIST).param("sinceRevision", "syv").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ugyldig værdi i adressen."));
        mvc.perform(get("/api/weeks/2026-11-10/shopping-list").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.weekStart").value("Ugen skal starte på en mandag."));
        mvc.perform(post("/api/weeks/2026-11-10/shopping-list/regenerate").with(member()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    // ---------- Opdater liste ----------

    @Test
    void opdaterListeSvarerMedHeleListen() throws Exception {
        when(service.regenerate(MONDAY)).thenReturn(list());
        mvc.perform(post(LIST + "/regenerate").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(7));
    }

    // ---------- Manuelle linjer ----------

    @Test
    void manuelLinjeGiver201MedLinjen() throws Exception {
        when(service.addLine(eq(MONDAY), any())).thenReturn(new ShoppingListLineResponse(41, LineSource.MANUAL, null,
                "Køkkenrulle", null, null, null, null, LineStatus.OPEN, false, null));
        mvc.perform(json(post(LIST + "/lines"), "{\"text\":\"  Køkken\\u0000rulle \"}").with(member()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(41))
                .andExpect(jsonPath("$.source").value("MANUAL"));
        // Teksten er renset for kontroltegn og trimmet, før servicen får den
        verify(service).addLine(MONDAY, new ShoppingListLineRequest("Køkkenrulle", null, null));
    }

    @Test
    void forLangTekstGiver400() throws Exception {
        mvc.perform(json(post(LIST + "/lines"), "{\"text\":\"" + "x".repeat(151) + "\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.text").value("Teksten må højst være 150 tegn."));
        mvc.perform(json(post(LIST + "/lines"), "{\"itemId\":3.5}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.itemId").value("Ugyldig værdi."));
        verifyNoInteractions(service);
    }

    @Test
    void servicensValideringGiver400MedFelt() throws Exception {
        when(service.addLine(eq(MONDAY), any()))
                .thenThrow(new InvalidInputException("itemId", "Varen findes ikke."));
        mvc.perform(json(post(LIST + "/lines"), "{\"itemId\":999}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.itemId").value("Varen findes ikke."));
    }

    // ---------- Afkrydsning ----------

    @Test
    void afkrydsningSvarerMedLinjen() throws Exception {
        when(service.changeStatus(40, LineStatus.BOUGHT)).thenReturn(tomater());
        mvc.perform(json(patch(LINE), "{\"status\":\"BOUGHT\"}").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BOUGHT"))
                .andExpect(jsonPath("$.updatedBy").value("A"));
    }

    @Test
    void ugyldigEllerManglendeStatusGiver400() throws Exception {
        mvc.perform(json(patch(LINE), "{\"status\":\"KØBT\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.status").value("Ugyldig værdi."));
        mvc.perform(json(patch(LINE), "{}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.status").value("Vælg OPEN, HAVE eller BOUGHT."));
        mvc.perform(json(patch("/api/shopping-list-lines/abc"), "{\"status\":\"HAVE\"}").with(member()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void statusSomTalEllerMedMellemrumGiver400() throws Exception {
        // QA trin 9: Jackson tager som standard imod enum-ordinaler (0, 1, 2 og "2") og trimmer "HAVE ", så 1 blev HAVE.
        // Kontrakten er OPEN, HAVE eller BOUGHT, og alt andet giver 400.
        for (String body : List.of("{\"status\":1}", "{\"status\":\"2\"}", "{\"status\":\"HAVE \"}")) {
            mvc.perform(json(patch(LINE), body).with(member()))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void tekstPåPræcis150TegnGodkendes() throws Exception {
        when(service.addLine(eq(MONDAY), any())).thenReturn(new ShoppingListLineResponse(42, LineSource.MANUAL, null,
                "x".repeat(150), null, null, null, null, LineStatus.OPEN, false, null));
        mvc.perform(json(post(LIST + "/lines"), "{\"text\":\"" + "x".repeat(150) + "\"}").with(member()))
                .andExpect(status().isCreated());
        // Kun mellemrum bliver null, og servicen afgør, at der mangler en tekst eller vare
        mvc.perform(json(post(LIST + "/lines"), "{\"text\":\"   \",\"itemId\":7}").with(member()))
                .andExpect(status().isCreated());
        verify(service).addLine(MONDAY, new ShoppingListLineRequest(null, 7, null));
    }

    @Test
    void fremmedLinjeGiver404() throws Exception {
        when(service.changeStatus(40, LineStatus.HAVE)).thenThrow(new NotFoundException("Linjen findes ikke."));
        mvc.perform(json(patch(LINE), "{\"status\":\"HAVE\"}").with(member()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Linjen findes ikke."));
    }

    // ---------- Sletning ----------

    @Test
    void manuelLinjeSlettesMed204() throws Exception {
        mvc.perform(delete(LINE).with(member())).andExpect(status().isNoContent());
        verify(service).deleteLine(40);
    }

    @Test
    void genereretLinjeGiver409() throws Exception {
        doThrow(new ConflictException(null, "Varen kommer fra ugeplanen og kan ikke slettes."))
                .when(service).deleteLine(40);
        mvc.perform(delete(LINE).with(member()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Varen kommer fra ugeplanen og kan ikke slettes."));
    }
}
