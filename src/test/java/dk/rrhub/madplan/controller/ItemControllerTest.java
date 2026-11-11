package dk.rrhub.madplan.controller;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.madplan.dto.ItemData;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.ItemAlias;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.service.ItemService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/items: adgang, validering og fejlsvar. Servicen er mocket, så der kræves ingen database. */
@WebMvcTest(ItemController.class)
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class ItemControllerTest {

    private static final String VALID = """
            {"name": "  Pasta  ", "departmentId": 5, "unit": "G", "packageSize": 500,
             "packageLabel": " pose ", "isStaple": false}""";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private ItemService service;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private Item pasta;

    @BeforeEach
    void setUp() {
        Household household = new Household("Testhusstand");
        Department kolonial = new Department(household, "Kolonial", (short) 5);
        ReflectionTestUtils.setField(kolonial, "id", 5);
        pasta = new Item(household, "Pasta", kolonial, Unit.G, new BigDecimal("500.000"), "pose", false);
        ReflectionTestUtils.setField(pasta, "id", 7);
        ReflectionTestUtils.setField(pasta.addAlias("spaghetti"), "id", 3);
    }

    private RequestPostProcessor member() {
        return tokenFor("user_test1");
    }

    private RequestPostProcessor tokenFor(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(get("/api/items")).andExpect(status().isUnauthorized());
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        mvc.perform(get("/api/items").with(tokenFor("user_fremmed"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/items").with(tokenFor("user_fremmed"))
                        .contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void medlemFårListen() throws Exception {
        when(service.search("pa")).thenReturn(List.of(pasta));
        mvc.perform(get("/api/items").param("q", "pa").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].name").value("Pasta"))
                .andExpect(jsonPath("$[0].departmentId").value(5))
                .andExpect(jsonPath("$[0].unit").value("G"))
                .andExpect(jsonPath("$[0].packageSize").value(500))
                .andExpect(jsonPath("$[0].packageLabel").value("pose"))
                .andExpect(jsonPath("$[0].isStaple").value(false))
                .andExpect(jsonPath("$[0].aliases").doesNotExist());
    }

    @Test
    void søgningRensesForKontroltegn() throws Exception {
        when(service.search("pa")).thenReturn(List.of(pasta));
        mvc.perform(get("/api/items").param("q", "p\u0000a").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Pasta"));
    }

    @Test
    void enVareMedAliasser() throws Exception {
        when(service.get(7)).thenReturn(pasta);
        mvc.perform(get("/api/items/7").with(member()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.departmentName").value("Kolonial"))
                .andExpect(jsonPath("$.aliases[0].id").value(3))
                .andExpect(jsonPath("$.aliases[0].alias").value("spaghetti"));
    }

    @Test
    void opretTrimmerOgGiver201() throws Exception {
        when(service.create(any())).thenReturn(pasta);
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/items/7"))
                .andExpect(jsonPath("$.id").value(7));
        verify(service).create(new ItemData("Pasta", 5, Unit.G, new BigDecimal("500"), "pose", false));
    }

    @Test
    void tomtPakkeordBliverNull() throws Exception {
        when(service.create(any())).thenReturn(pasta);
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Salt\",\"departmentId\":5,\"unit\":\"KG\",\"packageLabel\":\"  \",\"isStaple\":true}"))
                .andExpect(status().isCreated());
        verify(service).create(new ItemData("Salt", 5, Unit.KG, null, null, true));
    }

    @Test
    void valideringGiver400MedFelter() throws Exception {
        String invalid = """
                {"name": "   ", "departmentId": null, "unit": null, "packageSize": 0,
                 "packageLabel": "%s"}""".formatted("x".repeat(21));
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON).content(invalid))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Ret de markerede felter."))
                .andExpect(jsonPath("$.fields.name").value("Skriv varens navn."))
                .andExpect(jsonPath("$.fields.departmentId").value("Vælg en afdeling."))
                .andExpect(jsonPath("$.fields.unit").value("Vælg en enhed."))
                .andExpect(jsonPath("$.fields.packageSize").exists())
                .andExpect(jsonPath("$.fields.packageLabel").exists());
        verifyNoInteractions(service);
    }

    @Test
    void forLangtNavnGiver400() throws Exception {
        String body = "{\"name\":\"" + "x".repeat(101) + "\",\"departmentId\":5,\"unit\":\"G\"}";
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.name").value("Navnet må højst være 100 tegn."));
    }

    @Test
    void ukendtEnhedGiver400() throws Exception {
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Pasta\",\"departmentId\":5,\"unit\":\"KOP\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.unit").value("Ugyldig værdi."));
    }

    @Test
    void enhedSomTalEllerMedMellemrumGiver400() throws Exception {
        // Alle enums i API'et skal stå præcis som navnet (StrictEnumModule og fail-on-numbers-for-enums)
        for (String unit : List.of("0", "\"1\"", "\"G \"", "\" G\"")) {
            mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Pasta\",\"departmentId\":5,\"unit\":" + unit + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fields.unit").value("Ugyldig værdi."));
        }
        verifyNoInteractions(service);
    }

    @Test
    void ugyldigJsonGiver400() throws Exception {
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON).content("{nej"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    void dubletGiver409MedDanskBesked() throws Exception {
        when(service.create(any())).thenThrow(new ConflictException("name", "Der findes allerede en vare, der hedder »Pasta«."));
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("findes allerede")))
                .andExpect(jsonPath("$.fields.name", containsString("Pasta")));
    }

    @Test
    void fremmedAfdelingGiver400() throws Exception {
        when(service.create(any())).thenThrow(new InvalidInputException("departmentId", "Vælg en afdeling."));
        mvc.perform(post("/api/items").with(member()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.departmentId").value("Vælg en afdeling."));
    }

    @Test
    void fremmedIdGiver404() throws Exception {
        when(service.get(99)).thenThrow(new NotFoundException("Varen findes ikke."));
        when(service.update(eq(99), any())).thenThrow(new NotFoundException("Varen findes ikke."));
        doThrow(new NotFoundException("Varen findes ikke.")).when(service).delete(99);
        when(service.addAlias(99, "x")).thenThrow(new NotFoundException("Varen findes ikke."));
        doThrow(new NotFoundException("Aliasset findes ikke.")).when(service).deleteAlias(7, 99);

        mvc.perform(get("/api/items/99").with(member()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Varen findes ikke."));
        mvc.perform(put("/api/items/99").with(member()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/items/99").with(member())).andExpect(status().isNotFound());
        mvc.perform(post("/api/items/99/aliases").with(member()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"alias\":\"x\"}")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/items/7/aliases/99").with(member())).andExpect(status().isNotFound());
    }

    @Test
    void ugyldigtIdIAdressenGiver400() throws Exception {
        mvc.perform(get("/api/items/abc").with(member())).andExpect(status().isBadRequest());
    }

    @Test
    void retOgSlet() throws Exception {
        when(service.update(eq(7), any())).thenReturn(pasta);
        mvc.perform(put("/api/items/7").with(member()).contentType(MediaType.APPLICATION_JSON).content(VALID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Pasta"));
        mvc.perform(delete("/api/items/7").with(member())).andExpect(status().isNoContent());
        verify(service).delete(7);
    }

    @Test
    void sletVareDerBrugesGiver409() throws Exception {
        doThrow(new ConflictException(null, "Varen bruges og kan ikke slettes.")).when(service).delete(7);
        mvc.perform(delete("/api/items/7").with(member()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Varen bruges og kan ikke slettes."))
                .andExpect(jsonPath("$.fields").doesNotExist());
    }

    @Test
    void aliasOpretValideringOgDublet() throws Exception {
        ItemAlias alias = pasta.getAliases().getFirst();
        when(service.addAlias(7, "spaghetti")).thenReturn(alias);
        mvc.perform(post("/api/items/7/aliases").with(member()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alias\":\" spaghetti \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.alias").value("spaghetti"));

        mvc.perform(post("/api/items/7/aliases").with(member()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alias\":\"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.alias").exists());

        when(service.addAlias(7, "nudler")).thenThrow(new ConflictException("alias", "Navnet »nudler« bruges allerede som alias."));
        mvc.perform(post("/api/items/7/aliases").with(member()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"alias\":\"nudler\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.fields.alias").exists());

        mvc.perform(delete("/api/items/7/aliases/3").with(member())).andExpect(status().isNoContent());
        verify(service).deleteAlias(7, 3);
        verify(service, never()).addAlias(7, "  ");
    }
}
