package dk.rrhub.madplan.controller;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.madplan.dto.AdjustmentRequest;
import dk.rrhub.madplan.dto.AdjustmentResponse;
import dk.rrhub.madplan.dto.DayIngredientResponse;
import dk.rrhub.madplan.dto.PlanDayDetail;
import dk.rrhub.madplan.dto.PlanDayRequest;
import dk.rrhub.madplan.dto.PlanDayResponse;
import dk.rrhub.madplan.dto.PlanRecipeResponse;
import dk.rrhub.madplan.dto.WeekResponse;
import dk.rrhub.madplan.service.WeekPlanService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/weeks: adgang, adressens uge og dag, validering og svarets form. Servicen er mocket. Opdigtede data. */
@WebMvcTest(WeekPlanController.class)
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class WeekPlanControllerTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 9);
    private static final String BASE = "/api/weeks/2026-11-09";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private WeekPlanService service;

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

    /** Mandag: Testgryde til 2 + rester tirsdag til 3. Onsdag hjemme uden ret. Resten ude. */
    private static WeekResponse week() {
        List<PlanDayResponse> days = new ArrayList<>();
        days.add(new PlanDayResponse(1, MONDAY, true, 2, new PlanRecipeResponse(7, "Testgryde", 4, 1762603200123L),
                null, List.of(2), 5, true, true));
        days.add(new PlanDayResponse(2, MONDAY.plusDays(1), true, 3, null, 1, List.of(), null));
        days.add(new PlanDayResponse(3, MONDAY.plusDays(2), true, 2, null, null, List.of(), null));
        for (int d = 4; d <= 7; d++) {
            days.add(PlanDayResponse.away(d, MONDAY.plusDays(d - 1L)));
        }
        return new WeekResponse(MONDAY, 2, days);
    }

    // ---------- Adgang ----------

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":2}")).andExpect(status().isUnauthorized());
        mvc.perform(delete(BASE + "/days/1")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        RequestPostProcessor stranger = tokenFor("user_fremmed");
        mvc.perform(get(BASE).with(stranger)).andExpect(status().isForbidden());
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":2}").with(stranger)).andExpect(status().isForbidden());
        mvc.perform(delete(BASE + "/days/1").with(stranger)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void ukendtAdresseGiver404() throws Exception {
        mvc.perform(get("/api/weeks").with(member())).andExpect(status().isNotFound());
        mvc.perform(get(BASE + "/days").with(member())).andExpect(status().isNotFound());
        verifyNoInteractions(service);
    }

    // ---------- Svarets form ----------

    @Test
    void ugenHarSyvDageMedDatoRetOgRester() throws Exception {
        when(service.get(MONDAY)).thenReturn(week());
        mvc.perform(get(BASE).with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weekStart").value("2026-11-09"))
                .andExpect(jsonPath("$.defaultPersons").value(2))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[0].dayOfWeek").value(1))
                .andExpect(jsonPath("$.days[0].date").value("2026-11-09"))
                .andExpect(jsonPath("$.days[0].home").value(true))
                .andExpect(jsonPath("$.days[0].recipe.id").value(7))
                .andExpect(jsonPath("$.days[0].recipe.name").value("Testgryde"))
                .andExpect(jsonPath("$.days[0].recipe.servings").value(4))
                .andExpect(jsonPath("$.days[0].recipe.imageVersion").value(1762603200123L))
                .andExpect(jsonPath("$.days[0].leftoverDays[0]").value(2))
                .andExpect(jsonPath("$.days[0].totalPersons").value(5))
                .andExpect(jsonPath("$.days[0].adjusted").value(true))
                .andExpect(jsonPath("$.days[0].needsChoice").value(true))
                .andExpect(jsonPath("$.days[1].adjusted").value(false))
                .andExpect(jsonPath("$.days[1].needsChoice").value(false))
                .andExpect(jsonPath("$.days[1].leftoversFromDay").value(1))
                .andExpect(jsonPath("$.days[1].recipe").value((Object) null))
                .andExpect(jsonPath("$.days[2].home").value(true))
                .andExpect(jsonPath("$.days[6].date").value("2026-11-15"))
                .andExpect(jsonPath("$.days[6].home").value(false))
                .andExpect(jsonPath("$.days[6].persons").value((Object) null));
    }

    @Test
    void putSenderDagenVidereOgSvarerMedUgen() throws Exception {
        when(service.setDay(eq(MONDAY), eq(2), any())).thenReturn(week());
        mvc.perform(json(put(BASE + "/days/2"), "{\"persons\":3,\"recipeId\":null,\"leftoversFromDay\":1}")
                        .with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days[1].leftoversFromDay").value(1));
        verify(service).setDay(MONDAY, 2, new PlanDayRequest().withPersons(3).withRecipeId(null).withLeftoversFromDay(1));
    }

    @Test
    void putUdenPersonerErTilladt() throws Exception {
        when(service.setDay(eq(MONDAY), eq(3), any())).thenReturn(week());
        mvc.perform(json(put(BASE + "/days/3"), "{\"recipeId\":7}").with(member())).andExpect(status().isOk());
        verify(service).setDay(MONDAY, 3, PlanDayRequest.recipe(7));
    }

    @Test
    void udeladteFelterSkelnesFraNull() throws Exception {
        when(service.setDay(eq(MONDAY), anyInt(), any())).thenReturn(week());
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":3}").with(member())).andExpect(status().isOk());
        ArgumentCaptor<PlanDayRequest> captor = ArgumentCaptor.forClass(PlanDayRequest.class);
        verify(service).setDay(eq(MONDAY), eq(1), captor.capture());
        PlanDayRequest request = captor.getValue();
        assertEquals(3, request.persons());
        assertFalse(request.recipeIdSent());
        assertFalse(request.leftoversFromDaySent());
        assertFalse(request.personsSentAsNull());
        // En side åbnet før trin 7e sender aldrig adjustments: uændret, ikke tømt
        assertFalse(request.adjustmentsSent());
        assertNull(request.adjustments());

        mvc.perform(json(put(BASE + "/days/2"), "{\"recipeId\":null,\"persons\":null}").with(member()))
                .andExpect(status().isOk());
        verify(service).setDay(eq(MONDAY), eq(2), captor.capture());
        request = captor.getValue();
        assertTrue(request.recipeIdSent());
        assertNull(request.recipeId());
        assertTrue(request.personsSentAsNull());
        assertFalse(request.leftoversFromDaySent());
    }

    @Test
    void decimaltalSomPersonerGiver400() throws Exception {
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":2.5}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.persons").value("Ugyldig værdi."));
        mvc.perform(json(put(BASE + "/days/1"), "{\"recipeId\":7.0}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.recipeId").value("Ugyldig værdi."));
        verifyNoInteractions(service);
    }

    @Test
    void deleteSvarerMedUgen() throws Exception {
        when(service.removeDay(MONDAY, 3)).thenReturn(week());
        mvc.perform(delete(BASE + "/days/3").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(7));
    }

    // ---------- Ugyldig adresse ----------

    @Test
    void ugeDerIkkeStarterMandagGiver400() throws Exception {
        mvc.perform(get("/api/weeks/2026-11-10").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ugen skal starte på en mandag."))
                .andExpect(jsonPath("$.fields.weekStart").value("Ugen skal starte på en mandag."));
        mvc.perform(json(put("/api/weeks/2026-11-15/days/1"), "{\"persons\":2}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.weekStart").value("Ugen skal starte på en mandag."));
        mvc.perform(delete("/api/weeks/2026-11-11/days/1").with(member()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void ugeLangtUdeIFremtidenGiver400() throws Exception {
        // 2100-01-04 er en mandag
        mvc.perform(get("/api/weeks/2100-01-04").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.weekStart").value("Vælg en uge mellem år 2000 og 2099."));
        verifyNoInteractions(service);
    }

    @Test
    void ugyldigDatoGiver400() throws Exception {
        mvc.perform(get("/api/weeks/09-11-2026").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ugyldig værdi i adressen."));
        mvc.perform(get("/api/weeks/2026-02-30").with(member())).andExpect(status().isBadRequest());
        mvc.perform(json(put(BASE + "/days/mandag"), "{}").with(member())).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void dagUdenForUgenGiver400() throws Exception {
        mvc.perform(json(put(BASE + "/days/0"), "{\"persons\":2}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.dayOfWeek").value("Vælg en dag fra mandag (1) til søndag (7)."));
        mvc.perform(json(put(BASE + "/days/8"), "{\"persons\":2}").with(member()))
                .andExpect(status().isBadRequest());
        mvc.perform(delete(BASE + "/days/8").with(member())).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    // ---------- Ugyldig dag ----------

    @Test
    void personerUdenFor1Til20Giver400() throws Exception {
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":0}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.persons").value("Antal personer skal være mellem 1 og 20."));
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":21}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.persons").value("Antal personer skal være mellem 1 og 20."));
        mvc.perform(json(put(BASE + "/days/1"), "{\"persons\":\"to\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.persons").value("Ugyldig værdi."));
        verifyNoInteractions(service);
    }

    @Test
    void resterFraEnDagUdenForUgenGiver400() throws Exception {
        mvc.perform(json(put(BASE + "/days/2"), "{\"leftoversFromDay\":0}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.leftoversFromDay").value("Vælg en dag fra mandag til søndag."));
        verifyNoInteractions(service);
    }

    @Test
    void reglerFraServicenGiver400MedFelt() throws Exception {
        when(service.setDay(eq(MONDAY), eq(3), any())).thenThrow(InvalidInputException.ofFields(
                "Ret de markerede felter.",
                Map.of("leftoversFromDay", "Dagen er selv rester. Vælg dagen, hvor retten bliver lavet.")));
        mvc.perform(json(put(BASE + "/days/3"), "{\"leftoversFromDay\":2}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.leftoversFromDay")
                        .value("Dagen er selv rester. Vælg dagen, hvor retten bliver lavet."));

        when(service.setDay(eq(MONDAY), eq(4), any()))
                .thenThrow(new InvalidInputException("recipeId", "Retten findes ikke."));
        mvc.perform(json(put(BASE + "/days/4"), "{\"recipeId\":999999}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.recipeId").value("Retten findes ikke."));
    }

    @Test
    void ugyldigJsonGiver400() throws Exception {
        mvc.perform(json(put(BASE + "/days/1"), "{").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Forespørgslen kunne ikke læses."));
        verifyNoInteractions(service);
    }

    @Test
    void låsFejlVedSamtidigÆndringGiver409() throws Exception {
        when(service.setDay(eq(MONDAY), anyInt(), any())).thenThrow(new CannotAcquireLockException("deadlock"));
        mvc.perform(json(put(BASE + "/days/1"), "{\"recipeId\":7}").with(member()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Nogen ændrede det samme på samme tid. Prøv igen."));
    }

    // ---------- Tilpas til i dag (trin 7e) ----------

    @Test
    void adjustmentsSendesVidereSomListe() throws Exception {
        when(service.setDay(eq(MONDAY), eq(1), any())).thenReturn(week());
        mvc.perform(json(put(BASE + "/days/1"), """
                        {"adjustmentsForRecipeId": 13, "adjustments": [
                          {"kind": "CHOOSE", "ingredientId": 11},
                          {"kind": "REMOVE", "ingredientId": 12},
                          {"kind": "CHANGE", "ingredientId": 11, "amountText": " 200 ", "forPersons": 2},
                          {"kind": "ADD", "text": "1 dåse majs", "forPersons": 2, "itemId": 5}
                        ]}""").with(member()))
                .andExpect(status().isOk());
        verify(service).setDay(MONDAY, 1, new PlanDayRequest().withAdjustmentsForRecipeId(13).withAdjustments(List.of(
                AdjustmentRequest.choose(11), AdjustmentRequest.remove(12),
                AdjustmentRequest.change(11, "200", 2), AdjustmentRequest.add("1 dåse majs", 5, 2))));
    }

    @Test
    void tomListeOgNullSkelnes() throws Exception {
        when(service.setDay(eq(MONDAY), anyInt(), any())).thenReturn(week());
        ArgumentCaptor<PlanDayRequest> captor = ArgumentCaptor.forClass(PlanDayRequest.class);
        mvc.perform(json(put(BASE + "/days/1"), "{\"adjustments\": []}").with(member())).andExpect(status().isOk());
        verify(service).setDay(eq(MONDAY), eq(1), captor.capture());
        assertTrue(captor.getValue().adjustmentsSent());
        assertEquals(List.of(), captor.getValue().adjustments());

        mvc.perform(json(put(BASE + "/days/2"), "{\"adjustments\": null}").with(member())).andExpect(status().isOk());
        verify(service).setDay(eq(MONDAY), eq(2), captor.capture());
        assertTrue(captor.getValue().adjustmentsSentAsNull());
    }

    @Test
    void ugyldigTilpasningGiver400VedFeltet() throws Exception {
        mvc.perform(json(put(BASE + "/days/1"), """
                        {"adjustments": [{"kind": "CHANGE", "ingredientId": 1, "amountText": "2", "forPersons": 0},
                                         {"ingredientId": 2}]}""").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['adjustments[0].forPersons']")
                        .value("Antal personer skal være mellem 1 og 140."))
                .andExpect(jsonPath("$.fields['adjustments[1].kind']").value("Vælg, hvad der ændres."));
        mvc.perform(json(put(BASE + "/days/1"), "{\"adjustments\": [{\"kind\": \"RENAME\"}]}").with(member()))
                .andExpect(status().isBadRequest());
        // Højst 100 ændringer pr. dag
        String many = String.join(",", java.util.Collections.nCopies(101, "{\"kind\": \"REMOVE\", \"ingredientId\": 1}"));
        mvc.perform(json(put(BASE + "/days/1"), "{\"adjustments\": [" + many + "]}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.adjustments").value("Der er for mange ændringer på dagen."));
        verifyNoInteractions(service);
    }

    @Test
    void getDagenSvarerMedDagensVersion() throws Exception {
        when(service.getDay(MONDAY, 1)).thenReturn(new PlanDayDetail(1, MONDAY, 2,
                new PlanRecipeResponse(13, "Testpizza", 4, null), null, List.of(2), 4, true, false,
                List.of(new DayIngredientResponse(21, "Fyld", "500 g skinke", "skinke", 5, "Skinke", false, null,
                        new java.math.BigDecimal("400"), dk.rrhub.madplan.model.Unit.G, null, null, null, true, true,
                        true, false, true, false, null, new java.math.BigDecimal("500"))),
                List.of(new AdjustmentResponse(dk.rrhub.madplan.model.AdjustmentKind.CHANGE, "Fyld", "skinke", null,
                        null, null, new java.math.BigDecimal("200"), dk.rrhub.madplan.model.Unit.G, null, null, 2,
                        false))));
        mvc.perform(get(BASE + "/days/1").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipe.name").value("Testpizza"))
                .andExpect(jsonPath("$.totalPersons").value(4))
                .andExpect(jsonPath("$.adjusted").value(true))
                .andExpect(jsonPath("$.ingredients[0].ingredientId").value(21))
                .andExpect(jsonPath("$.ingredients[0].amount").value(400))
                .andExpect(jsonPath("$.ingredients[0].originalAmount").value(500))
                .andExpect(jsonPath("$.ingredients[0].changed").value(true))
                .andExpect(jsonPath("$.ingredients[0].isStaple").value(false))
                .andExpect(jsonPath("$.adjustments[0].kind").value("CHANGE"))
                .andExpect(jsonPath("$.adjustments[0].forPersons").value(2))
                .andExpect(jsonPath("$.adjustments[0].stale").value(false));
    }

    @Test
    void getDagUdenForUgenGiver400OgUdenTokenGiver401() throws Exception {
        mvc.perform(get(BASE + "/days/1")).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/days/8").with(member())).andExpect(status().isBadRequest());
    }
}
