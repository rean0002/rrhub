package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.exception.TooLargeException;
import dk.rrhub.core.exception.UnsupportedFormatException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeImage;
import dk.rrhub.madplan.repository.RecipeImageRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static dk.rrhub.madplan.service.TestJpegs.EXIF_SECRET;
import static dk.rrhub.madplan.service.TestJpegs.contains;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Gem, hent og slet billedet, uden database. Den ægte JpegSanitizer bruges, så billederne omkodes for alvor. */
class RecipeImageServiceTest {

    private static final int HOUSEHOLD = 1;
    private static final int RECIPE = 7;
    private static final int USER = 5;
    private static final Instant NOW = Instant.parse("2026-11-08T12:00:00.123456Z");

    private final RecipeRepository recipes = mock(RecipeRepository.class);
    private final RecipeImageRepository images = mock(RecipeImageRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final MutableClock clock = new MutableClock(NOW);
    private final RecipeImageStore store = new RecipeImageStore(recipes, images);
    private final JpegSanitizer sanitizer = spy(new JpegSanitizer());
    private final RecipeThumbnails thumbnails = new RecipeThumbnails();
    private final RecipeImageService service = new RecipeImageService(recipes, images, store, current, sanitizer,
            thumbnails, clock);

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
    }

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private byte[] storedBytes() {
        ArgumentCaptor<byte[]> data = ArgumentCaptor.forClass(byte[].class);
        verify(images).upsert(eq(RECIPE), data.capture(), anyShort(), anyShort(), any(), eq(USER));
        return data.getValue();
    }

    // ---------- Gem ----------

    @Test
    void gemLaaserOpskriftenOgGemmerDenOmkodedeJpeg() {
        long version = service.replace(RECIPE, TestJpegs.jpeg(800, 600));

        OffsetDateTime expected = OffsetDateTime.ofInstant(Instant.parse("2026-11-08T12:00:00.123Z"), ZoneOffset.UTC);
        assertEquals(expected.toInstant().toEpochMilli(), version);
        assertEquals(expected, recipe.getImageUpdatedAt());
        InOrder order = inOrder(recipes, sanitizer, images);
        order.verify(recipes).existsByIdAndHouseholdId(RECIPE, HOUSEHOLD);
        order.verify(sanitizer).sanitize(any());
        order.verify(recipes).findForUpdate(RECIPE, HOUSEHOLD);
        order.verify(images).upsert(eq(RECIPE), any(), eq((short) 800), eq((short) 600), eq(expected), eq(USER));
        assertTrue(JpegSanitizer.hasJpegSignature(storedBytes()));
    }

    @Test
    void detGemteBilledeHarIngenExif() {
        service.replace(RECIPE, TestJpegs.withExif(TestJpegs.jpeg(400, 300)));

        byte[] stored = storedBytes();
        assertFalse(TestJpegs.markersBeforeScan(stored).contains(0xE1));
        assertFalse(contains(stored, EXIF_SECRET.getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    void dataEfterBilledetGemmesIkke() {
        byte[] hidden = "skjult-efter-EOI".getBytes(StandardCharsets.US_ASCII);
        service.replace(RECIPE, TestJpegs.concat(TestJpegs.jpeg(200, 200), hidden));
        assertFalse(contains(storedBytes(), hidden));
    }

    @Test
    void imageVersionSkifterVedNytBillede() {
        long first = service.replace(RECIPE, TestJpegs.jpeg(100, 100));
        clock.instant = NOW.plusSeconds(5);
        long second = service.replace(RECIPE, TestJpegs.jpeg(120, 100));

        assertEquals(first + 5000, second);
        assertEquals(second, recipe.getImageUpdatedAt().toInstant().toEpochMilli());
    }

    @Test
    void imageVersionSkifterOgsaaIndenForSammeMillisekund() {
        long first = service.replace(RECIPE, TestJpegs.jpeg(100, 100));
        long second = service.replace(RECIPE, TestJpegs.jpeg(100, 100));
        assertTrue(second > first, first + " -> " + second);
    }

    @Test
    void fremmedOpskriftGiver404FoerBilledetAfkodes() {
        when(recipes.existsByIdAndHouseholdId(RECIPE, HOUSEHOLD)).thenReturn(false);

        assertThrows(NotFoundException.class, () -> service.replace(RECIPE, TestJpegs.jpeg(100, 100)));
        // Selv en ugyldig fil giver 404, ikke 415: et fremmed id koster ingen CPU
        assertThrows(NotFoundException.class, () -> service.replace(RECIPE, TestJpegs.png(10, 10)));
        verify(sanitizer, never()).sanitize(any());
        verify(recipes, never()).findForUpdate(anyInt(), anyInt());
        verify(images, never()).upsert(anyInt(), any(), anyShort(), anyShort(), any(), any());
    }

    @Test
    void opskriftSletUnderOmkodningGiver404() {
        when(recipes.findForUpdate(RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.replace(RECIPE, TestJpegs.jpeg(100, 100)));
        verify(images, never()).upsert(anyInt(), any(), anyShort(), anyShort(), any(), any());
    }

    @Test
    void replaceErIkkeTransaktionelMenStoreEr() throws NoSuchMethodException {
        // Omkodningen må ikke holde en databaseforbindelse; kun den korte gem-del er en transaktion
        assertNull(RecipeImageService.class.getMethod("replace", Integer.class, byte[].class)
                .getAnnotation(org.springframework.transaction.annotation.Transactional.class));
        assertNotNull(RecipeImageStore.class.getMethod("save", Integer.class, Integer.class,
                JpegSanitizer.CleanJpeg.class, Integer.class, OffsetDateTime.class)
                .getAnnotation(org.springframework.transaction.annotation.Transactional.class));
    }

    @Test
    void ugyldigtBilledeAfvisesFoerOpskriftenLaases() {
        assertThrows(UnsupportedFormatException.class, () -> service.replace(RECIPE, TestJpegs.png(50, 50)));
        assertThrows(InvalidInputException.class, () -> service.replace(RECIPE, TestJpegs.jpeg(1700, 20)));
        assertThrows(TooLargeException.class,
                () -> service.replace(RECIPE, new byte[JpegSanitizer.MAX_BYTES + 1]));

        verify(recipes, never()).findForUpdate(anyInt(), anyInt());
        verify(images, never()).upsert(anyInt(), any(), anyShort(), anyShort(), any(), any());
        assertNull(recipe.getImageUpdatedAt());
    }

    // ---------- Hent ----------

    @Test
    void hentGiverDeGemteBytesOgVersionen() {
        byte[] jpeg = TestJpegs.jpeg(10, 10);
        OffsetDateTime uploaded = OffsetDateTime.ofInstant(Instant.parse("2026-11-08T12:00:00.123Z"), ZoneOffset.UTC);
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(
                new RecipeImage(RECIPE, jpeg, (short) 10, (short) 10, uploaded, null)));

        StoredImage image = service.image(RECIPE);
        assertArrayEquals(jpeg, image.data());
        assertEquals(uploaded.toInstant().toEpochMilli(), image.version());
    }

    @Test
    void hentUdenBilledeEllerFremmedIdGiver404() {
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.image(RECIPE));
    }

    // ---------- Slet ----------

    @Test
    void sletFjernerBilledetOgVersionen() {
        service.replace(RECIPE, TestJpegs.jpeg(100, 100));
        when(images.deleteImage(RECIPE)).thenReturn(1);

        service.delete(RECIPE);

        verify(images).deleteImage(RECIPE);
        assertNull(recipe.getImageUpdatedAt());
    }

    @Test
    void sletUdenBilledeGiver404() {
        when(images.deleteImage(RECIPE)).thenReturn(0);
        assertThrows(NotFoundException.class, () -> service.delete(RECIPE));
    }

    @Test
    void sletFremmedOpskriftGiver404() {
        when(recipes.findForUpdate(RECIPE, HOUSEHOLD)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.delete(RECIPE));
        verify(images, never()).deleteImage(anyInt());
    }

    /** Et ur, som testen kan stille frem. */
    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    // ---------- Lille udgave ----------

    @Test
    void lilleUdgaveLavesEnGangOgHuskes() {
        OffsetDateTime uploaded = OffsetDateTime.parse("2026-11-08T12:00:00.123Z");
        recipe.imageReplaced(uploaded);
        long version = recipe.getImageUpdatedAt().toInstant().toEpochMilli();
        when(recipes.findByIdAndHouseholdId(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        when(images.findForHousehold(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(new RecipeImage(RECIPE,
                TestJpegs.jpeg(1200, 900), (short) 1200, (short) 900, recipe.getImageUpdatedAt(), null)));

        StoredImage first = service.thumbnail(RECIPE);
        StoredImage second = service.thumbnail(RECIPE);

        assertEquals(version, first.version());
        assertArrayEquals(first.data(), second.data());
        // Anden gang hentes kun opskriften, ikke billedet
        verify(images, org.mockito.Mockito.times(1)).findForHousehold(RECIPE, HOUSEHOLD);
    }

    @Test
    void lilleUdgaveUdenBilledeEllerFremmedIdGiver404() {
        when(recipes.findByIdAndHouseholdId(RECIPE, HOUSEHOLD)).thenReturn(Optional.of(recipe)); // uden billede
        when(recipes.findByIdAndHouseholdId(99, HOUSEHOLD)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.thumbnail(RECIPE));
        assertThrows(NotFoundException.class, () -> service.thumbnail(99));
        verify(images, never()).findForHousehold(anyInt(), anyInt());
    }
}
