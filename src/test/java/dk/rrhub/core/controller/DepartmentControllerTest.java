package dk.rrhub.core.controller;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.core.service.DepartmentService;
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

import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** /api/departments: adgang, liste og rækkefølge. Servicen er mocket. */
@WebMvcTest(DepartmentController.class)
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class DepartmentControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private DepartmentService service;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private RequestPostProcessor tokenFor(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    private static Department department(String name, int sortOrder, int id) {
        Department d = new Department(new Household("Testhusstand"), name, (short) sortOrder);
        ReflectionTestUtils.setField(d, "id", id);
        return d;
    }

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(get("/api/departments")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/departments/order").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        mvc.perform(get("/api/departments").with(tokenFor("user_fremmed"))).andExpect(status().isForbidden());
        mvc.perform(put("/api/departments/order").with(tokenFor("user_fremmed"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void medlemFårAfdelingerneISortering() throws Exception {
        when(service.list()).thenReturn(List.of(department("Frugt & grønt", 1, 11), department("Brød", 2, 12)));
        mvc.perform(get("/api/departments").with(tokenFor("user_test1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(11))
                .andExpect(jsonPath("$[0].name").value("Frugt & grønt"))
                .andExpect(jsonPath("$[0].sortOrder").value(1))
                .andExpect(jsonPath("$[1].name").value("Brød"));
    }

    @Test
    void nyRækkefølge() throws Exception {
        when(service.reorder(List.of(12, 11))).thenReturn(List.of(department("Brød", 1, 12), department("Frugt & grønt", 2, 11)));
        mvc.perform(put("/api/departments/order").with(tokenFor("user_test1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[12,11]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(12))
                .andExpect(jsonPath("$[0].sortOrder").value(1));
        verify(service).reorder(List.of(12, 11));
    }

    @Test
    void ugyldigRækkefølgeGiver400() throws Exception {
        when(service.reorder(List.of(11, 99))).thenThrow(
                new InvalidInputException("ids", "Listen skal indeholde alle husstandens afdelinger præcis én gang."));
        mvc.perform(put("/api/departments/order").with(tokenFor("user_test1"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[11,99]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Listen skal indeholde alle husstandens afdelinger præcis én gang."));
    }

    @Test
    void tomEllerManglendeListeGiver400() throws Exception {
        for (String body : List.of("{\"ids\":[]}", "{}", "{\"ids\":[1,null]}", "{\"ids\":\"x\"}")) {
            mvc.perform(put("/api/departments/order").with(tokenFor("user_test1"))
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").exists());
        }
        verifyNoInteractions(service);
    }
}
