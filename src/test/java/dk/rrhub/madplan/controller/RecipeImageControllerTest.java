package dk.rrhub.madplan.controller;

import dk.rrhub.core.exception.ServiceBusyException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.security.ClerkConfig;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.core.security.SecurityConfig;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeImage;
import dk.rrhub.madplan.repository.RecipeImageRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.service.JpegSanitizer;
import dk.rrhub.madplan.service.RecipeImageService;
import dk.rrhub.madplan.service.RecipeImageStore;
import dk.rrhub.madplan.service.RecipeThumbnails;
import dk.rrhub.madplan.service.TestJpegs;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Optional;

import static dk.rrhub.madplan.service.TestJpegs.EXIF_SECRET;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /api/recipes/{id}/image: adgang, statuskoder og headere. Servicen og JpegSanitizer er de ægte, så billederne
 * tjekkes og omkodes for alvor; kun repositories og CurrentHousehold er mocket, så der kræves ingen database.
 * Alle billeder laves i testen.
 */
@WebMvcTest(RecipeImageController.class)
@Import({SecurityConfig.class, ClerkConfig.class, HouseholdMembers.class, RecipeImageService.class,
        RecipeImageStore.class, JpegSanitizer.class, RecipeThumbnails.class})
@TestPropertySource(properties = {
        "rrhub.household-members=user_test1:A",
        "clerk.publishable-key=pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ",
})
class RecipeImageControllerTest {

    private static final int HOUSEHOLD = 1;
    private static final int RECIPE = 7;
    private static final int FOREIGN_RECIPE = 99;
    private static final int USER = 5;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @MockitoBean
    private RecipeRepository recipes;

    @MockitoBean
    private RecipeImageRepository images;

    @MockitoBean
    private CurrentHousehold current;

    @MockitoSpyBean
    private JpegSanitizer sanitizer;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private Recipe recipe;

    @BeforeEach
    void setUp() {
        Household household = withId(new Household("Testhusstand"), HOUSEHOLD);
        AppUser user = withId(new AppUser(household, "user_test1", "A"), USER);
        recipe = withId(new Recipe(household, "Testret", (short) 2, null, null), RECIPE);
        when(current.currentUser()).thenReturn(user);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        when(recipes.existsByIdAndHouseholdId(RECIPE, HOUSEHOLD)).thenReturn(true);
        when(recipes.findForUpdate(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        // Et id fra en anden husstand findes ikke, set fra denne husstand
        when(recipes.existsByIdAndHouseholdId(FOREIGN_RECIPE, HOUSEHOLD)).thenReturn(false);
        when(recipes.findForUpdate(FOREIGN_RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
        when(images.findForHousehold(FOREIGN_RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
    }

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private RequestPostProcessor member() {
        return tokenFor("user_test1");
    }

    private RequestPostProcessor tokenFor(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    /** PUT med feltet "image". Filnavn og Content-Type er bevidst vildledende i nogle tests. */
    private static MockMultipartHttpServletRequestBuilder upload(int recipeId, String filename, String contentType,
                                                                  byte[] data) {
        MockMultipartHttpServletRequestBuilder request = multipart(HttpMethod.PUT, "/api/recipes/{id}/image", recipeId);
        request.file(new MockMultipartFile("image", filename, contentType, data));
        return request;
    }

    private static MockMultipartHttpServletRequestBuilder upload(int recipeId, byte[] data) {
        return upload(recipeId, "billede.jpg", MediaType.IMAGE_JPEG_VALUE, data);
    }

    private byte[] storedBytes() {
        ArgumentCaptor<byte[]> data = ArgumentCaptor.forClass(byte[].class);
        verify(images).upsert(eq(RECIPE), data.capture(), anyShort(), anyShort(), any(), eq(USER));
        return data.getValue();
    }

    private void verifyNothingStored() {
        verify(images, never()).upsert(anyInt(), any(), anyShort(), anyShort(), any(), any());
    }

    // ---------- Adgang ----------

    @Test
    void udenTokenGiver401() throws Exception {
        mvc.perform(upload(RECIPE, TestJpegs.jpeg(10, 10))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes/7/image")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/recipes/7/image")).andExpect(status().isUnauthorized());
        verifyNothingStored();
    }

    @Test
    void ikkeMedlemGiver403() throws Exception {
        RequestPostProcessor stranger = tokenFor("user_fremmed");
        mvc.perform(upload(RECIPE, TestJpegs.jpeg(10, 10)).with(stranger)).andExpect(status().isForbidden());
        mvc.perform(get("/api/recipes/7/image").with(stranger)).andExpect(status().isForbidden());
        mvc.perform(delete("/api/recipes/7/image").with(stranger)).andExpect(status().isForbidden());
        verifyNothingStored();
    }

    // ---------- PUT ----------

    @Test
    void gyldigJpegGiver200MedImageVersion() throws Exception {
        MvcResult result = mvc.perform(upload(RECIPE, TestJpegs.jpeg(1200, 800)).with(member()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andReturn();

        long version = recipe.getImageUpdatedAt().toInstant().toEpochMilli();
        assertEquals("{\"imageVersion\":" + version + "}", result.getResponse().getContentAsString());
        verify(images).upsert(eq(RECIPE), any(), eq((short) 1200), eq((short) 800), any(), eq(USER));
    }

    @Test
    void detGemteBilledeHarIngenExif() throws Exception {
        mvc.perform(upload(RECIPE, TestJpegs.withExif(TestJpegs.jpeg(400, 300))).with(member()))
                .andExpect(status().isOk());

        byte[] stored = storedBytes();
        assertFalse(TestJpegs.markersBeforeScan(stored).contains(0xE1));
        assertFalse(TestJpegs.contains(stored, EXIF_SECRET.getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    void imageVersionSkifterVedNytBillede() throws Exception {
        String first = mvc.perform(upload(RECIPE, TestJpegs.jpeg(100, 100)).with(member()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String second = mvc.perform(upload(RECIPE, TestJpegs.jpeg(100, 100)).with(member()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertNotEquals(first, second);
    }

    @Test
    void pngGiver415SelvMedJpegFilnavnOgContentType() throws Exception {
        mvc.perform(upload(RECIPE, "billede.jpg", MediaType.IMAGE_JPEG_VALUE, TestJpegs.png(50, 50)).with(member()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value("Filen er ikke et JPEG-billede."));
        verifyNothingStored();
    }

    @Test
    void tekstForklaedtSomJpegGiver415() throws Exception {
        byte[] text = "ikke et billede".getBytes(StandardCharsets.UTF_8);
        mvc.perform(upload(RECIPE, "billede.jpg", MediaType.IMAGE_JPEG_VALUE, text).with(member()))
                .andExpect(status().isUnsupportedMediaType());

        byte[] fakeSignature = TestJpegs.concat(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF},
                "ikke et billede".repeat(10).getBytes(StandardCharsets.UTF_8));
        mvc.perform(upload(RECIPE, "billede.jpg", MediaType.IMAGE_JPEG_VALUE, fakeSignature).with(member()))
                .andExpect(status().isUnsupportedMediaType());
        verifyNothingStored();
    }

    @Test
    void jpegSomImageIoIkkeKanLaeseGiver415MedDanskBesked() throws Exception {
        mvc.perform(upload(RECIPE, TestJpegs.withSofMarker(TestJpegs.jpeg(32, 32), 0xC9)).with(member()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.message").value(
                        "Billedet kunne ikke læses. Gem det som et almindeligt JPEG-billede, og prøv igen."));
        verifyNothingStored();
    }

    @Test
    void over1MbGiver413() throws Exception {
        byte[] big = new byte[JpegSanitizer.MAX_BYTES + 1];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;
        mvc.perform(upload(RECIPE, big).with(member()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("Billedet er for stort. Det må højst fylde 1 MB."));
        verifyNothingStored();
    }

    /**
     * I drift stopper Spring en for stor upload, mens forespørgslen læses (MaxUploadSizeExceededException).
     * MockMvc håndhæver ikke grænsen, så her kastes undtagelsen i stedet, for at se at den bliver til 413, ikke 500.
     */
    @Test
    void springsUploadgraenseGiver413() throws Exception {
        doThrow(new MaxUploadSizeExceededException(JpegSanitizer.MAX_BYTES)).when(sanitizer).sanitize(any());
        mvc.perform(upload(RECIPE, TestJpegs.jpeg(10, 10)).with(member()))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.message").value("Billedet er for stort. Det må højst fylde 1 MB."));
    }

    @Test
    void optagetServerGiver503MedRetryAfter() throws Exception {
        doThrow(new ServiceBusyException("Serveren er ved at gemme andre billeder. Prøv igen om lidt."))
                .when(sanitizer).sanitize(any());
        mvc.perform(upload(RECIPE, TestJpegs.jpeg(10, 10)).with(member()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Retry-After", "5"))
                .andExpect(jsonPath("$.message").value("Serveren er ved at gemme andre billeder. Prøv igen om lidt."));
        verifyNothingStored();
    }

    @Test
    void cpuBombeGiver415() throws Exception {
        byte[] bomb = TestJpegs.withExtraScans(TestJpegs.progressiveJpeg(200, 200), 100);
        mvc.perform(upload(RECIPE, bomb).with(member()))
                .andExpect(status().isUnsupportedMediaType());
        verifyNothingStored();
    }

    @Test
    void over1600PixelsGiver400() throws Exception {
        mvc.perform(upload(RECIPE, TestJpegs.jpeg(1601, 20)).with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.image").exists());
        mvc.perform(upload(RECIPE, TestJpegs.withDeclaredSize(TestJpegs.jpeg(16, 16), 30000, 30000)).with(member()))
                .andExpect(status().isBadRequest());
        verifyNothingStored();
    }

    @Test
    void fremmedIdGiver404() throws Exception {
        mvc.perform(upload(FOREIGN_RECIPE, TestJpegs.jpeg(100, 100)).with(member()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Opskriften findes ikke."));
        verify(sanitizer, never()).sanitize(any());
        verifyNothingStored();
    }

    @Test
    void udenFeltetImageGiver400() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(HttpMethod.PUT, "/api/recipes/7/image");
        request.file(new MockMultipartFile("billede", "x.jpg", MediaType.IMAGE_JPEG_VALUE, TestJpegs.jpeg(10, 10)));
        mvc.perform(request.with(member()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fields.image").value("Vælg et billede."));
        verifyNothingStored();
    }

    @Test
    void tomFilGiver400() throws Exception {
        mvc.perform(upload(RECIPE, new byte[0]).with(member())).andExpect(status().isBadRequest());
        verifyNothingStored();
    }

    @Test
    void ikkeMultipartGiver415() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/recipes/7/image")
                        .contentType(MediaType.IMAGE_JPEG).content(TestJpegs.jpeg(10, 10)).with(member()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Forespørgslen har et format, serveren ikke tager imod."));
        verifyNothingStored();
    }

    // ---------- GET ----------

    private static final OffsetDateTime UPLOADED =
            OffsetDateTime.parse("2026-11-08T12:00:00.123Z");
    private static final long VERSION = UPLOADED.toInstant().toEpochMilli();

    private byte[] storedImage() {
        byte[] jpeg = TestJpegs.jpeg(20, 10);
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(
                new RecipeImage(RECIPE, jpeg, (short) 20, (short) 10, UPLOADED, null)));
        return jpeg;
    }

    @Test
    void hentMedNuvaerendeVersionCachesEtAar() throws Exception {
        byte[] jpeg = storedImage();

        MvcResult result = mvc.perform(get("/api/recipes/7/image").param("v", String.valueOf(VERSION)).with(member()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().stringValues("Cache-Control", "private, max-age=31536000, immutable"))
                .andExpect(header().stringValues("X-Content-Type-Options", "nosniff"))
                .andExpect(header().doesNotExist("Pragma"))
                .andExpect(header().doesNotExist("Expires"))
                .andReturn();
        assertArrayEquals(jpeg, result.getResponse().getContentAsByteArray());
    }

    @Test
    void hentUdenEllerMedGammelVersionCachesIkkeFast() throws Exception {
        byte[] jpeg = storedImage();

        mvc.perform(get("/api/recipes/7/image").with(member()))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", "private, no-cache"))
                .andExpect(header().stringValues("X-Content-Type-Options", "nosniff"));
        MvcResult old = mvc.perform(get("/api/recipes/7/image").param("v", String.valueOf(VERSION - 1))
                        .with(member()))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", "private, no-cache"))
                .andReturn();
        assertArrayEquals(jpeg, old.getResponse().getContentAsByteArray());
    }

    @Test
    void ugyldigVersionGiver400() throws Exception {
        mvc.perform(get("/api/recipes/7/image").param("v", "abc").with(member()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void fejlSkrivesSomJsonSelvMedAcceptImageJpeg() throws Exception {
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
        mvc.perform(get("/api/recipes/7/image").accept(MediaType.IMAGE_JPEG).with(member()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Opskriften har intet billede."));
        mvc.perform(get("/api/recipes/99/image").accept(MediaType.IMAGE_JPEG).with(member()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
        mvc.perform(upload(RECIPE, TestJpegs.png(10, 10)).accept(MediaType.IMAGE_JPEG).with(member()))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.message").value("Filen er ikke et JPEG-billede."));
    }

    @Test
    void hentUdenBilledeGiver404() throws Exception {
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
        mvc.perform(get("/api/recipes/7/image").with(member()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Opskriften har intet billede."));
    }

    @Test
    void hentFremmedIdGiver404() throws Exception {
        mvc.perform(get("/api/recipes/99/image").with(member())).andExpect(status().isNotFound());
    }

    @Test
    void ugyldigtIdGiver400() throws Exception {
        mvc.perform(get("/api/recipes/abc/image").with(member())).andExpect(status().isBadRequest());
    }

    // ---------- GET ?size=thumb ----------

    /** Et billede på 1200 x 800 på retten, med samme version på opskriften og billedet. */
    private void storedLargeImage() {
        recipe.imageReplaced(UPLOADED);
        when(recipes.findByIdAndHouseholdId(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(
                new RecipeImage(RECIPE, TestJpegs.jpeg(1200, 800), (short) 1200, (short) 800, UPLOADED, null)));
    }

    @Test
    void lilleUdgaveErEnMindreJpegOgCachesSomDetStore() throws Exception {
        storedLargeImage();
        long version = recipe.getImageUpdatedAt().toInstant().toEpochMilli();

        MvcResult result = mvc.perform(get("/api/recipes/7/image").param("v", String.valueOf(version))
                        .param("size", "thumb").with(member()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().stringValues("Cache-Control", "private, max-age=31536000, immutable"))
                .andExpect(header().stringValues("X-Content-Type-Options", "nosniff"))
                .andReturn();
        java.awt.image.BufferedImage thumb = javax.imageio.ImageIO.read(
                new java.io.ByteArrayInputStream(result.getResponse().getContentAsByteArray()));
        assertEquals(480, thumb.getWidth());
        assertEquals(320, thumb.getHeight());

        mvc.perform(get("/api/recipes/7/image").param("size", "thumb").with(member()))
                .andExpect(status().isOk())
                .andExpect(header().stringValues("Cache-Control", "private, no-cache"));
        // Den lille udgave huskes: billedet hentes højst én gang fra databasen
        verify(images, org.mockito.Mockito.atMost(1)).findForHousehold(RECIPE, HOUSEHOLD);
    }

    @Test
    void lilleUdgaveKraeverLoginOgMedlemskab() throws Exception {
        mvc.perform(get("/api/recipes/7/image").param("size", "thumb")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/recipes/7/image").param("size", "thumb").with(tokenFor("user_fremmed")))
                .andExpect(status().isForbidden());
    }

    @Test
    void lilleUdgaveUdenBilledeEllerFremmedIdGiver404() throws Exception {
        when(recipes.findByIdAndHouseholdId(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(recipe)); // uden billede
        when(recipes.findByIdAndHouseholdId(FOREIGN_RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
        mvc.perform(get("/api/recipes/7/image").param("size", "thumb").with(member()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Opskriften har intet billede."));
        mvc.perform(get("/api/recipes/99/image").param("size", "thumb").with(member()))
                .andExpect(status().isNotFound());
    }

    @Test
    void ukendtStoerrelseGiver400() throws Exception {
        mvc.perform(get("/api/recipes/7/image").param("size", "stor").with(member()))
                .andExpect(status().isBadRequest());
    }

    // ---------- DELETE ----------

    @Test
    void sletGiver204() throws Exception {
        recipe.imageReplaced(OffsetDateTime.now());
        when(images.deleteImage(RECIPE)).thenReturn(1);

        mvc.perform(delete("/api/recipes/7/image").with(member())).andExpect(status().isNoContent());

        verify(images).deleteImage(RECIPE);
        assertNull(recipe.getImageUpdatedAt());
    }

    @Test
    void sletUdenBilledeGiver404() throws Exception {
        when(images.deleteImage(RECIPE)).thenReturn(0);
        mvc.perform(delete("/api/recipes/7/image").with(member())).andExpect(status().isNotFound());
    }

    @Test
    void sletFremmedIdGiver404() throws Exception {
        mvc.perform(delete("/api/recipes/99/image").with(member())).andExpect(status().isNotFound());
        verify(images, never()).deleteImage(anyInt());
    }
}
