package dk.rrhub.madplan.controller;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.madplan.dto.MentionResponse;
import dk.rrhub.madplan.dto.RecipeComponentResponse;
import dk.rrhub.madplan.dto.RecipeDetail;
import dk.rrhub.madplan.dto.RecipeIngredientRequest;
import dk.rrhub.madplan.dto.RecipeIngredientResponse;
import dk.rrhub.madplan.dto.RecipeRequest;
import dk.rrhub.madplan.dto.RecipeStepResponse;
import dk.rrhub.madplan.dto.RecipeSummary;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.parse.LinkedIngredient;
import dk.rrhub.madplan.parse.ParsedStep;
import dk.rrhub.madplan.parse.RecipeParseResult;
import dk.rrhub.madplan.parse.RecipeTextParts;
import dk.rrhub.madplan.service.RecipeService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/recipes: adgang, validering og fejlsvar. Servicen er mocket, så der kræves ingen database. Opdigtede data. */
@WebMvcTest(RecipeController.class)
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class RecipeControllerTest {

    private static final String VALID = """
            {"name": "  Testgryde  ", "servings": 4, "sourceUrl": "https://example.com/gryde", "notes": "  ",
             "steps": [{"text": " Hak løget. "}, {"text": "Kom fløden i."}],
             "ingredients": [
               {"choosable": false, "rawText": "1 løg", "group": " Gryde ", "amount": 1, "unit": "STK", "name": "løg",
                "itemId": 3, "stepIndexes": [0, 1]},
               {"choosable": false, "rawText": "3-4 gulerødder", "amountMin": 3, "amount": 4, "unit": "STK", "name": "gulerødder",
                "stepIndexes": [1]},
               {"choosable": false, "rawText": "1 bundt persille", "amount": 1, "unit": "PK", "unitLabel": "bundt", "name": "persille"},
               {"choosable": false, "rawText": "2 fed hvidløg", "amount": 2, "unitLabel": "fed", "name": "hvidløg", "group": ""}
             ]}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private RecipeService service;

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

    private static RecipeDetail detail() {
        RecipeIngredientResponse loeg = new RecipeIngredientResponse(11, 0, "Gryde", "1 løg", "løg", 3, "Løg", false,
                null, new BigDecimal("1"), Unit.STK, null, null, List.of(0, 1), null, null, true);
        RecipeIngredientResponse persille = new RecipeIngredientResponse(12, 1, null, "1 bundt persille", "persille",
                null, null, false, null, new BigDecimal("1"), Unit.PK, "bundt", null, List.of(), null, null, false);
        RecipeStepResponse step = new RecipeStepResponse(0, "Hak løget.", List.of(11),
                List.of(new MentionResponse(11, 4, 9)));
        return new RecipeDetail(7, "Testgryde", 4, "https://example.com/gryde", "Tip til sidst", true, null,
                List.of(loeg, persille), List.of(step), 1);
    }

    /** En gyldig opskrift med én ingrediens, hvor {@code ingredient} er JSON for den. */
    private static String withIngredient(String ingredient) {
        return """
                {"name": "Testret", "servings": 2, "steps": [{"text": "Bland alt."}],
                 "ingredients": [%s]}""".formatted(ingredient);
    }

    // ---------- Adgang ----------

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(get("/api/recipes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes/7")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/recipes"), VALID)).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/recipes/parse"), "{}")).andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/recipes/split"), "{\"text\":\"x\"}")).andExpect(status().isUnauthorized());
        mvc.perform(json(put("/api/recipes/7"), VALID)).andExpect(status().isUnauthorized());
        mvc.perform(json(patch("/api/recipes/7/favorite"), "{\"favorite\":true}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/recipes/7")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        RequestPostProcessor stranger = tokenFor("user_fremmed");
        mvc.perform(get("/api/recipes").with(stranger)).andExpect(status().isForbidden());
        mvc.perform(get("/api/recipes/7").with(stranger)).andExpect(status().isForbidden());
        mvc.perform(json(post("/api/recipes"), VALID).with(stranger)).andExpect(status().isForbidden());
        mvc.perform(json(post("/api/recipes/parse"), "{}").with(stranger)).andExpect(status().isForbidden());
        mvc.perform(json(post("/api/recipes/split"), "{\"text\":\"x\"}").with(stranger))
                .andExpect(status().isForbidden());
        mvc.perform(json(put("/api/recipes/7"), VALID).with(stranger)).andExpect(status().isForbidden());
        mvc.perform(json(patch("/api/recipes/7/favorite"), "{\"favorite\":true}").with(stranger))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/recipes/7").with(stranger)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    // ---------- Parse ----------

    @Test
    void parseSenderNavnetTilbageOgServingsNull() throws Exception {
        LinkedIngredient vand = new LinkedIngredient("Vand til at dække", null, "Gryde", null, null, null, null,
                "Vand", "til at dække", null, 1, "Vand", true, List.of(0, 2), 30, "vand");
        LinkedIngredient cup = new LinkedIngredient("1 cup mel", null, null, null, new BigDecimal("237"), Unit.ML,
                null, "mel", null, "1 cup", null, null, false, null);
        when(service.parse("ingredienser", "trin")).thenReturn(new RecipeParseResult(List.of(vand, cup),
                List.of(new ParsedStep("Kog vandet.")), "Tip", 1));
        mvc.perform(json(post("/api/recipes/parse"),
                        "{\"name\":\"Testgryde | 4 personer\",\"ingredientsText\":\"ingredienser\",\"stepsText\":\"trin\"}")
                        .with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Testgryde | 4 personer"))
                .andExpect(jsonPath("$.servings").value((Object) null))
                .andExpect(jsonPath("$.ingredients[0].isStaple").value(true))
                .andExpect(jsonPath("$.ingredients[0].itemName").value("Vand"))
                .andExpect(jsonPath("$.ingredients[0].group").value("Gryde"))
                .andExpect(jsonPath("$.ingredients[0].stepIndexes", contains(0, 2)))
                .andExpect(jsonPath("$.ingredients[0].choosable").value(false))
                .andExpect(jsonPath("$.ingredients[0].splitFrom").value((Object) null))
                .andExpect(jsonPath("$.ingredients[0].matchedAliasId").value(30))
                .andExpect(jsonPath("$.ingredients[0].matchedAlias").value("vand"))
                .andExpect(jsonPath("$.ingredients[1].matchedAliasId").value((Object) null))
                .andExpect(jsonPath("$.ingredients[1].convertedFrom").value("1 cup"))
                .andExpect(jsonPath("$.ingredients[1].amount").value(237))
                .andExpect(jsonPath("$.ingredients[1].stepIndexes", empty()))
                .andExpect(jsonPath("$.steps[0].text").value("Kog vandet."))
                .andExpect(jsonPath("$.notes").value("Tip"))
                .andExpect(jsonPath("$.unknownCount").value(1));
    }

    @Test
    void parseForStorTekstAfvisesFørParseren() throws Exception {
        String big = "x".repeat(10_001);
        mvc.perform(json(post("/api/recipes/parse"),
                        "{\"ingredientsText\":\"" + big + "\",\"stepsText\":\"" + big + "\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.ingredientsText").value("Ingredienserne er for lange. Der må højst være 10.000 tegn."))
                .andExpect(jsonPath("$.fields.stepsText").value("Fremgangsmåden er for lang. Der må højst være 10.000 tegn."));
        verifyNoInteractions(service);
    }

    @Test
    void parseForMangeLinjerFraParserenGiver400() throws Exception {
        when(service.parse(any(), any())).thenThrow(new InvalidInputException("ingredientsText",
                "Der er for mange linjer. Der må højst være 200 ingredienslinjer."));
        mvc.perform(json(post("/api/recipes/parse"), "{\"ingredientsText\":\"x\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.ingredientsText").value("Der er for mange linjer. Der må højst være 200 ingredienslinjer."));
    }

    @Test
    void parseForLangTitelGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes/parse"), "{\"name\":\"" + "x".repeat(301) + "\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").exists());
        verifyNoInteractions(service);
    }

    // ---------- Indsæt hele teksten (split) ----------

    @Test
    void splitSenderFelterneTilbageOgFjernerKontroltegn() throws Exception {
        when(service.split("Testgryde\nDu skal bruge:\n1 løg")).thenReturn(new RecipeTextParts("Testgryde", 4,
                "1 løg", "1. Hak løget.", null, List.of("Gem den her")));
        mvc.perform(json(post("/api/recipes/split"), "{\"text\":\"  Test\\u0000gryde\\r\\nDu skal bruge:\\n1 løg \"}")
                        .with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Testgryde"))
                .andExpect(jsonPath("$.servings").value(4))
                .andExpect(jsonPath("$.ingredientsText").value("1 løg"))
                .andExpect(jsonPath("$.stepsText").value("1. Hak løget."))
                .andExpect(jsonPath("$.notes").value((Object) null))
                .andExpect(jsonPath("$.skippedLines[0]").value("Gem den her"));
    }

    @Test
    void splitTomOgForLangTekstGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes/split"), "{\"text\":\"  \"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.text").value("Indsæt teksten fra opskriften."));
        mvc.perform(json(post("/api/recipes/split"), "{\"text\":\"" + "x".repeat(20_001) + "\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.text").value("Teksten er for lang. Der må højst være 20.000 tegn."));
        verifyNoInteractions(service);
    }

    // ---------- Liste og hent ----------

    @Test
    void listeMedSøgningOgFavorit() throws Exception {
        when(service.search("gryde", true)).thenReturn(List.of(new RecipeSummary(7, "Testgryde", 4, true, null, 2)));
        mvc.perform(get("/api/recipes").param("q", "gryde").param("favorite", "true").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].name").value("Testgryde"))
                .andExpect(jsonPath("$[0].servings").value(4))
                .andExpect(jsonPath("$[0].isFavorite").value(true))
                .andExpect(jsonPath("$[0].imageVersion").value((Object) null))
                .andExpect(jsonPath("$[0].unknownCount").value(2));
    }

    @Test
    void søgningRensesForKontroltegnOgAfkortes() throws Exception {
        when(service.search(any(), any())).thenReturn(List.of());
        mvc.perform(get("/api/recipes").param("q", "gry\u0000de").with(member())).andExpect(status().isOk());
        verify(service).search("gryde", null);
        mvc.perform(get("/api/recipes").param("q", "x".repeat(200)).with(member())).andExpect(status().isOk());
        verify(service).search("x".repeat(150), null);
    }

    @Test
    void listeUdenFiltre() throws Exception {
        when(service.search(null, null)).thenReturn(List.of());
        mvc.perform(get("/api/recipes").with(member())).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        verify(service).search(null, null);
    }

    @Test
    void henterHeleOpskriften() throws Exception {
        when(service.get(7)).thenReturn(detail());
        mvc.perform(get("/api/recipes/7").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.sourceUrl").value("https://example.com/gryde"))
                .andExpect(jsonPath("$.notes").value("Tip til sidst"))
                .andExpect(jsonPath("$.isFavorite").value(true))
                .andExpect(jsonPath("$.imageVersion").value((Object) null))
                .andExpect(jsonPath("$.unknownCount").value(1))
                .andExpect(jsonPath("$.ingredients[0].id").value(11))
                .andExpect(jsonPath("$.ingredients[0].position").value(0))
                .andExpect(jsonPath("$.ingredients[0].group").value("Gryde"))
                .andExpect(jsonPath("$.ingredients[0].itemId").value(3))
                .andExpect(jsonPath("$.ingredients[0].itemName").value("Løg"))
                .andExpect(jsonPath("$.ingredients[0].isStaple").value(false))
                .andExpect(jsonPath("$.ingredients[0].amount").value(1))
                .andExpect(jsonPath("$.ingredients[0].unit").value("STK"))
                .andExpect(jsonPath("$.ingredients[0].stepIndexes", contains(0, 1)))
                .andExpect(jsonPath("$.ingredients[0].choosable").value(true))
                .andExpect(jsonPath("$.ingredients[1].choosable").value(false))
                .andExpect(jsonPath("$.ingredients[1].stepIndexes", empty()))
                .andExpect(jsonPath("$.ingredients[1].unitLabel").value("bundt"))
                .andExpect(jsonPath("$.ingredients[1].itemId").value((Object) null))
                .andExpect(jsonPath("$.steps[0].position").value(0))
                .andExpect(jsonPath("$.steps[0].text").value("Hak løget."))
                .andExpect(jsonPath("$.steps[0].ingredientIds[0]").value(11))
                .andExpect(jsonPath("$.steps[0].mentions[0].ingredientId").value(11))
                .andExpect(jsonPath("$.steps[0].mentions[0].start").value(4))
                .andExpect(jsonPath("$.steps[0].mentions[0].end").value(9));
    }

    // ---------- Opret, ret, favorit, slet ----------

    @Test
    void opretTrimmerOgGiver201() throws Exception {
        when(service.create(any())).thenReturn(detail());
        mvc.perform(json(post("/api/recipes"), VALID).with(member()))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/recipes/7"))
                .andExpect(jsonPath("$.id").value(7));
        ArgumentCaptor<RecipeRequest> captor = ArgumentCaptor.forClass(RecipeRequest.class);
        verify(service).create(captor.capture());
        RecipeRequest request = captor.getValue();
        assertEquals("Testgryde", request.name());
        assertNull(request.notes());
        assertEquals("Hak løget.", request.steps().get(0).text());
        assertEquals("Gryde", request.ingredients().get(0).group());
        assertEquals(List.of(0, 1), request.ingredients().get(0).stepIndexes());
        assertEquals(List.of(1), request.ingredients().get(1).stepIndexes());
        assertEquals(List.of(), request.ingredients().get(2).stepIndexes()); // mangler: intet trin
        assertNull(request.ingredients().get(3).group());
        assertEquals("bundt", request.ingredients().get(2).unitLabel());
        assertEquals(new BigDecimal("3"), request.ingredients().get(1).amountMin());
    }

    @Test
    void nulTegnFjernesOgGiverIkke409() throws Exception {
        // Tidligere nåede NUL databasen og gav en misvisende 409. Nu fjernes kontroltegn i DTO'erne.
        when(service.create(any())).thenReturn(detail());
        String body = """
                {"name": "Test\\u0000gryde", "servings": 2, "notes": "Tip\\u0000",
                 "steps": [{"text": "Rør\\u0000 rundt."}],
                 "ingredients": [{"choosable": false, "rawText": "1\\u0000 løg", "name": "løg\\u0000", "amount": 1, "unit": "STK"}]}""";
        mvc.perform(json(post("/api/recipes"), body).with(member())).andExpect(status().isCreated());
        ArgumentCaptor<RecipeRequest> captor = ArgumentCaptor.forClass(RecipeRequest.class);
        verify(service).create(captor.capture());
        RecipeRequest request = captor.getValue();
        assertEquals("Testgryde", request.name());
        assertEquals("Tip", request.notes());
        assertEquals("Rør rundt.", request.steps().get(0).text());
        assertEquals("1 løg", request.ingredients().get(0).rawText());
        assertEquals("løg", request.ingredients().get(0).name());
    }

    @Test
    void navnMedKunNulTegnGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), "{\"name\":\"\\u0000\",\"servings\":2}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").value("Skriv rettens navn."));
        verifyNoInteractions(service);
    }

    @Test
    void opretUdenTrinOgIngredienserErTilladt() throws Exception {
        when(service.create(any())).thenReturn(detail());
        mvc.perform(json(post("/api/recipes"), "{\"name\":\"Tom ret\",\"servings\":1}").with(member()))
                .andExpect(status().isCreated());
        ArgumentCaptor<RecipeRequest> captor = ArgumentCaptor.forClass(RecipeRequest.class);
        verify(service).create(captor.capture());
        assertEquals(List.of(), captor.getValue().steps());
        assertEquals(List.of(), captor.getValue().ingredients());
    }

    @Test
    void retGiver200() throws Exception {
        when(service.update(eq(7), any())).thenReturn(detail());
        mvc.perform(json(put("/api/recipes/7"), VALID).with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Testgryde"));
        verify(service).update(eq(7), any());
    }

    @Test
    void favoritOgSlet() throws Exception {
        when(service.setFavorite(7, false)).thenReturn(new RecipeSummary(7, "Testgryde", 4, false, null, 0));
        mvc.perform(json(patch("/api/recipes/7/favorite"), "{\"favorite\":false}").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isFavorite").value(false));
        mvc.perform(delete("/api/recipes/7").with(member())).andExpect(status().isNoContent());
        verify(service).delete(7);
    }

    @Test
    void favoritUdenVærdiGiver400() throws Exception {
        mvc.perform(json(patch("/api/recipes/7/favorite"), "{}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.favorite").exists());
        verify(service, org.mockito.Mockito.never()).setFavorite(any(), anyBoolean());
    }

    // ---------- Validering ----------

    @Test
    void ugyldigeStepIndexesGiver400MedFeltsti() throws Exception {
        String body = """
                {"name": "Testret", "servings": 2, "steps": [{"text": "Hak løget."}, {"text": "Steg løget."}],
                 "ingredients": [
                   {"choosable": false, "rawText": "1 løg", "amount": 1, "unit": "STK", "name": "løg", "stepIndexes": [0, 1, 1]},
                   {"choosable": false, "rawText": "salt", "name": "salt", "stepIndexes": [0, 2]},
                   {"choosable": false, "rawText": "peber", "name": "peber", "stepIndexes": [-1]},
                   {"choosable": false, "rawText": "olie", "name": "olie", "stepIndexes": [null]},
                   {"choosable": false, "rawText": "vand", "name": "vand", "stepIndexes": []}
                 ]}""";
        mvc.perform(json(post("/api/recipes"), body).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ret de markerede felter."))
                .andExpect(jsonPath("$.fields['ingredients[1].stepIndexes']").value("Trinnet findes ikke."))
                .andExpect(jsonPath("$.fields['ingredients[2].stepIndexes']").value("Trinnet findes ikke."))
                .andExpect(jsonPath("$.fields['ingredients[3].stepIndexes']").value("Trinnet findes ikke."))
                // Samme trin to gange er ikke en fejl; det tæller som ét (RecipeService)
                .andExpect(jsonPath("$.fields['ingredients[0].stepIndexes']").doesNotExist())
                .andExpect(jsonPath("$.fields['ingredients[4].stepIndexes']").doesNotExist());
        verifyNoInteractions(service);
    }

    @Test
    void stepIndexesUdenTrinGiver400() throws Exception {
        String body = """
                {"name": "Testret", "servings": 2,
                 "ingredients": [{"choosable": false, "rawText": "salt", "name": "salt", "stepIndexes": [0]}]}""";
        mvc.perform(json(put("/api/recipes/7"), body).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].stepIndexes']").exists());
        verifyNoInteractions(service);
    }

    @Test
    void stepIndexesMedDecimaltalEllerEtEnkeltTalGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient("""
                        {"choosable": false, "rawText": "salt", "name": "salt", "stepIndexes": [0.5]}""")).with(member()))
                .andExpect(status().isBadRequest());
        mvc.perform(json(post("/api/recipes"), withIngredient("""
                        {"choosable": false, "rawText": "salt", "name": "salt", "stepIndexes": 0}""")).with(member()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void detGamleFeltStepIndexAfvisesMedEnSamletBesked() throws Exception {
        // En side åbnet før opdateringen sender stepIndex; koblingerne må ikke forsvinde stille
        for (String legacy : List.of("\"stepIndex\": 0", "\"stepIndex\": null")) {
            mvc.perform(json(post("/api/recipes"), withIngredient("""
                            {"choosable": false, "rawText": "salt", "name": "salt", %s}""".formatted(legacy))).with(member()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Siden er forældet. Kopiér teksten, og genindlæs siden."))
                    .andExpect(jsonPath("$.fields").doesNotExist()); // ingen feltfejl: beskeden står øverst
            mvc.perform(json(put("/api/recipes/7"), withIngredient("""
                            {"choosable": false, "rawText": "salt", "name": "salt", "stepIndexes": [0], %s}""".formatted(legacy)))
                            .with(member()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Siden er forældet. Kopiér teksten, og genindlæs siden."));
        }
        verifyNoInteractions(service);
    }

    // ---------- "Vælg selv"-grupper (trin 7d) ----------

    @Test
    void udenChoosableAfvisesSomForældetSide() throws Exception {
        // En side åbnet før trin 7d sender ikke choosable; en "vælg selv"-gruppe må ikke blive almindelig stille
        for (String field : List.of("", ", \"choosable\": null")) {
            mvc.perform(json(put("/api/recipes/7"), withIngredient("""
                            {"rawText": "salt", "group": "Fyld", "name": "salt", "stepIndexes": [0]%s}"""
                            .formatted(field))).with(member()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Siden er forældet. Kopiér teksten, og genindlæs siden."))
                    .andExpect(jsonPath("$.fields").doesNotExist());
        }
        verifyNoInteractions(service);
    }

    @Test
    void choosableGemmesPåEnGruppe() throws Exception {
        when(service.create(any())).thenReturn(detail());
        mvc.perform(json(post("/api/recipes"), withIngredient("""
                        {"choosable": true, "rawText": "500 g skinke", "group": "Fyld", "name": "skinke"},
                        {"choosable": true, "rawText": "250 g champignon", "group": "Fyld", "name": "champignon"},
                        {"choosable": false, "rawText": "1 tsk salt", "group": "Dej", "name": "salt"}"""))
                        .with(member()))
                .andExpect(status().isCreated());
        ArgumentCaptor<RecipeRequest> captor = ArgumentCaptor.forClass(RecipeRequest.class);
        verify(service).create(captor.capture());
        List<RecipeIngredientRequest> sent = captor.getValue().ingredients();
        assertTrue(sent.get(0).toData().choosable());
        assertTrue(sent.get(1).toData().choosable());
        assertFalse(sent.get(2).toData().choosable());
    }

    @Test
    void choosableUdenGruppeEllerUensIGruppenGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient("""
                        {"choosable": true, "rawText": "salt", "name": "salt"},
                        {"choosable": true, "rawText": "1 skinke", "group": "Fyld", "name": "skinke"},
                        {"choosable": false, "rawText": "1 ananas", "group": "Fyld", "name": "ananas"},
                        {"choosable": true, "rawText": "1 tomat", "group": "Fyld", "name": "tomat"}"""))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].choosable']")
                        .value("Kun en gruppe kan være »vælg selv«. Skriv en overskrift som »Fyld (vælg):«."))
                .andExpect(jsonPath("$.fields['ingredients[1].choosable']").doesNotExist())
                .andExpect(jsonPath("$.fields['ingredients[2].choosable']")
                        .value("Hele gruppen skal være »vælg selv«, eller ingen af linjerne."))
                .andExpect(jsonPath("$.fields['ingredients[3].choosable']").doesNotExist());
        verifyNoInteractions(service);
    }

    @Test
    void enGruppeMedÉnLinjeMåGodtVæreChoosable() throws Exception {
        when(service.create(any())).thenReturn(detail());
        mvc.perform(json(post("/api/recipes"), withIngredient("""
                        {"choosable": true, "rawText": "1 dl parmesan", "group": "Topping", "name": "parmesan"}"""))
                        .with(member()))
                .andExpect(status().isCreated());
    }

    @Test
    void udenDetGamleFeltGemmesSomFør() throws Exception {
        when(service.create(any())).thenReturn(detail());
        mvc.perform(json(post("/api/recipes"), withIngredient("""
                        {"choosable": false, "rawText": "salt", "name": "salt", "stepIndexes": [0]}""")).with(member()))
                .andExpect(status().isCreated());
        ArgumentCaptor<RecipeRequest> captor = ArgumentCaptor.forClass(RecipeRequest.class);
        verify(service).create(captor.capture());
        assertNull(captor.getValue().ingredients().get(0).legacyStepIndex());
    }

    @Test
    void amountMinSkalVæreMindreEndAmount() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"4-4 æg\",\"amountMin\":4,\"amount\":4,\"unit\":\"STK\",\"name\":\"æg\"}"))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].amountMin']")
                        .value("Den laveste mængde skal være mindre end den højeste."));
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"æg\",\"amountMin\":2,\"name\":\"æg\"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].amountMin']").exists());
        verifyNoInteractions(service);
    }

    @Test
    void enhedOgOrdUdenPakkeGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"2 dl fed\",\"amount\":2,\"unit\":\"DL\",\"unitLabel\":\"fed\",\"name\":\"hvidløg\"}"))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].unitLabel']").exists());
        verifyNoInteractions(service);
    }

    @Test
    void enhedUdenMængdeGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"g mel\",\"unit\":\"G\",\"name\":\"mel\"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].unit']").value("En enhed kræver en mængde."));
    }

    @Test
    void mængdeSkalVærePositivOgIkkeForStor() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"0 g mel\",\"amount\":0,\"unit\":\"G\",\"name\":\"mel\"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].amount']").value("Mængden skal være større end 0."));
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"mange g mel\",\"amount\":10000000,\"unit\":\"G\",\"name\":\"mel\"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].amount']").exists());
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"x\",\"amount\":1.2345,\"unit\":\"G\",\"name\":\"mel\"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].amount']").exists());
        verifyNoInteractions(service);
    }

    @Test
    void javascriptLinkGiver400() throws Exception {
        String body = "{\"name\":\"Testret\",\"servings\":2,\"sourceUrl\":\"javascript:alert(1)\"}";
        mvc.perform(json(post("/api/recipes"), body).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.sourceUrl").value("Linket skal starte med http:// eller https://."));
        String ftp = "{\"name\":\"Testret\",\"servings\":2,\"sourceUrl\":\"ftp://example.com\"}";
        mvc.perform(json(post("/api/recipes"), ftp).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.sourceUrl").exists());
        String tooLong = "{\"name\":\"Testret\",\"servings\":2,\"sourceUrl\":\"https://example.com/"
                + "a".repeat(500) + "\"}";
        mvc.perform(json(post("/api/recipes"), tooLong).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.sourceUrl").exists());
        verifyNoInteractions(service);
    }

    @Test
    void tomtIngrediensnavnGiver400() throws Exception {
        // Som parserens "1 cup": mængde og enhed, men intet navn
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"1 cup\",\"amount\":237,\"unit\":\"ML\",\"name\":\"  \"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].name']").value("Skriv ingrediensens navn."));
        verifyNoInteractions(service);
    }

    @Test
    void tomtNavnOgForkerteFelterPåOpskriften() throws Exception {
        String body = """
                {"name": "   ", "servings": 51, "notes": "%s", "steps": [{"text": " "}]}""".formatted("x".repeat(10_001));
        mvc.perform(json(post("/api/recipes"), body).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").value("Skriv rettens navn."))
                .andExpect(jsonPath("$.fields.servings").value("Antal personer skal være mellem 1 og 50."))
                .andExpect(jsonPath("$.fields.notes").exists())
                .andExpect(jsonPath("$.fields['steps[0].text']").value("Skriv trinnets tekst."));
        mvc.perform(json(post("/api/recipes"), "{\"name\":\"Testret\"}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.servings").value("Skriv antal personer."));
        verifyNoInteractions(service);
    }

    @Test
    void forMangeTrinOgIngredienserGiver400() throws Exception {
        String steps = String.join(",", Collections.nCopies(101, "{\"text\":\"Rør rundt.\"}"));
        mvc.perform(json(post("/api/recipes"), "{\"name\":\"Testret\",\"servings\":2,\"steps\":[" + steps + "]}")
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.steps").value("Der må højst være 100 trin."));
        String ingredients = String.join(",", Collections.nCopies(201, "{\"choosable\":false,\"rawText\":\"salt\",\"name\":\"salt\"}"));
        mvc.perform(json(post("/api/recipes"), "{\"name\":\"Testret\",\"servings\":2,\"ingredients\":["
                        + ingredients + "]}").with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.ingredients").value("Der må højst være 200 ingredienser."));
        verifyNoInteractions(service);
    }

    @Test
    void forLangeFelterIIngrediensen() throws Exception {
        String ingredient = """
                {"choosable": false, "rawText": "%s", "group": "%s", "name": "%s", "unitLabel": "%s", "note": "%s"}""".formatted(
                "r".repeat(201), "g".repeat(61), "n".repeat(101), "u".repeat(21), "o".repeat(101));
        mvc.perform(json(post("/api/recipes"), withIngredient(ingredient)).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].rawText']").exists())
                .andExpect(jsonPath("$.fields['ingredients[0].group']").exists())
                .andExpect(jsonPath("$.fields['ingredients[0].name']").exists())
                .andExpect(jsonPath("$.fields['ingredients[0].unitLabel']").exists())
                .andExpect(jsonPath("$.fields['ingredients[0].note']").exists());
    }

    @Test
    void nullIListenGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), "{\"name\":\"Testret\",\"servings\":2,\"ingredients\":[null]}")
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.ingredients").value("En ingrediens mangler."));
    }

    @Test
    void vareFraAndenHusstandGiver400MedFeltsti() throws Exception {
        when(service.create(any())).thenThrow(InvalidInputException.ofFields("Ret de markerede felter.",
                Map.of("ingredients[0].itemId", "Varen findes ikke.")));
        mvc.perform(json(post("/api/recipes"), VALID).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ret de markerede felter."))
                .andExpect(jsonPath("$.fields['ingredients[0].itemId']").value("Varen findes ikke."));
    }

    @Test
    void decimaltalSomPortionerGiver400() throws Exception {
        // spring.jackson.deserialization.accept-float-as-int=false: 2.5 afrundes ikke til 2
        mvc.perform(json(post("/api/recipes"), VALID.replace("\"servings\": 4", "\"servings\": 2.5")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.servings").value("Ugyldig værdi."));
        verifyNoInteractions(service);
    }

    @Test
    void ukendtEnhedGiver400() throws Exception {
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"1 kop mel\",\"amount\":1,\"unit\":\"KOP\",\"name\":\"mel\"}")).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.unit").value("Ugyldig værdi."));
    }

    @Test
    void samtidigÆndringGiver409() throws Exception {
        when(service.update(eq(7), any())).thenThrow(
                new ObjectOptimisticLockingFailureException(dk.rrhub.madplan.model.RecipeStep.class, 70));
        mvc.perform(json(put("/api/recipes/7"), VALID).with(member()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Opskriften blev ændret samtidig. Hent den igen."));
    }

    @Test
    void feltfejlBeholderRækkefølgen() throws Exception {
        Map<String, String> fields = new java.util.LinkedHashMap<>();
        fields.put("ingredients[2].itemId", "Varen findes ikke.");
        fields.put("ingredients[10].itemId", "Varen findes ikke.");
        when(service.create(any())).thenThrow(InvalidInputException.ofFields("Ret de markerede felter.", fields));
        String body = mvc.perform(json(post("/api/recipes"), VALID).with(member()))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(body.indexOf("ingredients[2]") < body.indexOf("ingredients[10]"), body);
    }

    // ---------- Fremmede id'er ----------

    @Test
    void fremmedIdGiver404() throws Exception {
        NotFoundException notFound = new NotFoundException("Opskriften findes ikke.");
        when(service.get(99)).thenThrow(notFound);
        when(service.update(eq(99), any())).thenThrow(notFound);
        when(service.setFavorite(99, true)).thenThrow(notFound);
        doThrow(notFound).when(service).delete(99);

        mvc.perform(get("/api/recipes/99").with(member()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Opskriften findes ikke."));
        mvc.perform(json(put("/api/recipes/99"), VALID).with(member())).andExpect(status().isNotFound());
        mvc.perform(json(patch("/api/recipes/99/favorite"), "{\"favorite\":true}").with(member()))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/recipes/99").with(member())).andExpect(status().isNotFound());
    }

    @Test
    void ugyldigtIdIAdressenGiver400() throws Exception {
        mvc.perform(get("/api/recipes/abc").with(member())).andExpect(status().isBadRequest());
    }

    // ---------- Del-opskrifter (trin 6h) ----------

    private static final String GUACAMOLE_LINE =
            "{\"choosable\":false,\"rawText\":\"1 portion guacamole\",\"amount\":1,\"unitLabel\":\"portion\",\"name\":\"guacamole\","
                    + "\"componentRecipeId\":30%s}";

    @Test
    void delOpskriftSendesTilServicenOgVisesIGet() throws Exception {
        when(service.create(any())).thenReturn(detail());
        mvc.perform(json(post("/api/recipes"), withIngredient(GUACAMOLE_LINE.formatted(""))).with(member()))
                .andExpect(status().isCreated());
        ArgumentCaptor<RecipeRequest> captor = ArgumentCaptor.forClass(RecipeRequest.class);
        verify(service).create(captor.capture());
        assertEquals(30, captor.getValue().ingredients().get(0).componentRecipeId());

        RecipeIngredientResponse line = new RecipeIngredientResponse(13, 0, null, "1 portion guacamole", "guacamole",
                null, null, false, null, BigDecimal.ONE, null, "portion", null, List.of(0), 30, "Guacamole", false);
        RecipeIngredientResponse avocado = new RecipeIngredientResponse(300, 0, null, "3 avocado", "avocado",
                null, null, false, null, new BigDecimal("3"), Unit.STK, null, null, List.of(0), null, null, false);
        RecipeComponentResponse component = new RecipeComponentResponse(30, "Guacamole", 4, List.of(avocado),
                List.of(new RecipeStepResponse(0, "Mos avocadoen.", List.of(300), List.of())), "Tip");
        when(service.get(7)).thenReturn(new RecipeDetail(7, "Testtacos", 2, null, null, false, null, List.of(line),
                List.of(), 0, List.of(component)));
        mvc.perform(get("/api/recipes/7").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ingredients[0].componentRecipeId").value(30))
                .andExpect(jsonPath("$.ingredients[0].componentRecipeName").value("Guacamole"))
                .andExpect(jsonPath("$.components[0].recipeId").value(30))
                .andExpect(jsonPath("$.components[0].servings").value(4))
                .andExpect(jsonPath("$.components[0].ingredients[0].name").value("avocado"))
                .andExpect(jsonPath("$.components[0].steps[0].ingredientIds[0]").value(300))
                .andExpect(jsonPath("$.components[0].notes").value("Tip"));
    }

    @Test
    void almindeligOpskriftHarTomComponents() throws Exception {
        when(service.get(7)).thenReturn(detail());
        mvc.perform(get("/api/recipes/7").with(member()))
                .andExpect(jsonPath("$.components").isEmpty())
                .andExpect(jsonPath("$.ingredients[0].componentRecipeId").doesNotExist());
    }

    @Test
    void delOpskriftMedVareEnhedEllerIntervalGiver400() throws Exception {
        String field = "$.fields['ingredients[0].componentRecipeId']";
        mvc.perform(json(post("/api/recipes"), withIngredient(GUACAMOLE_LINE.formatted(",\"itemId\":3")))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(field).value("En del-opskrift kan ikke også være en vare."));
        mvc.perform(json(post("/api/recipes"), withIngredient(GUACAMOLE_LINE.formatted(",\"unit\":\"STK\"")))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(field).exists());
        mvc.perform(json(post("/api/recipes"), withIngredient(GUACAMOLE_LINE.formatted(",\"amountMin\":0.5")))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(field).value("En del-opskrift kan ikke have et interval. Skriv fx »1 portion«."));
        mvc.perform(json(post("/api/recipes"), withIngredient(
                        "{\"choosable\":false,\"rawText\":\"portion guacamole\",\"name\":\"guacamole\",\"componentRecipeId\":30}"))
                        .with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath(field).exists());
        verifyNoInteractions(service);
    }

    @Test
    void sammeDelOpskriftToGangeGiver400VedDenAnden() throws Exception {
        String body = withIngredient(GUACAMOLE_LINE.formatted("") + "," + GUACAMOLE_LINE.formatted(""));
        mvc.perform(json(post("/api/recipes"), body).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[1].componentRecipeId']")
                        .value("Guacamole står der allerede. Ret antallet på den første linje i stedet."))
                .andExpect(jsonPath("$.fields['ingredients[0].componentRecipeId']").doesNotExist());
        verifyNoInteractions(service);
    }

    @Test
    void navnIFejlenTolkesAldrigSomSkabelon() throws Exception {
        String line = "{\"choosable\":false,\"rawText\":\"1 portion x\",\"amount\":1,\"unitLabel\":\"portion\","
                + "\"name\":\"{min} ${1+1} \\\\ sovs\",\"componentRecipeId\":30}";
        mvc.perform(json(post("/api/recipes"), withIngredient(line + "," + line)).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[1].componentRecipeId']")
                        .value("{min} ${1+1} \\ sovs står der allerede. Ret antallet på den første linje i stedet."));
        verifyNoInteractions(service);
    }

    @Test
    void fremmedDelOpskriftOgToNiveauerGiver400FraServicen() throws Exception {
        when(service.update(eq(7), any())).thenThrow(InvalidInputException.ofFields("Ret de markerede felter.",
                Map.of("ingredients[0].componentRecipeId", "Opskriften findes ikke.")));
        mvc.perform(json(put("/api/recipes/7"), withIngredient(GUACAMOLE_LINE.formatted(""))).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields['ingredients[0].componentRecipeId']").value("Opskriften findes ikke."));
    }

    @Test
    void sletningAfBrugtDelOpskriftGiver409() throws Exception {
        doThrow(new ConflictException(null, "Guacamole bruges i Testbowl og Testtacos. Fjern den derfra først."))
                .when(service).delete(30);
        mvc.perform(delete("/api/recipes/30").with(member()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Guacamole bruges i Testbowl og Testtacos. Fjern den derfra først."))
                .andExpect(jsonPath("$.fields").doesNotExist());
    }
}
