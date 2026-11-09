package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.ServiceBusyException;
import dk.rrhub.core.exception.TooLargeException;
import dk.rrhub.core.exception.UnsupportedFormatException;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Semaphore;

import static dk.rrhub.madplan.service.TestJpegs.EXIF_SECRET;
import static dk.rrhub.madplan.service.TestJpegs.concat;
import static dk.rrhub.madplan.service.TestJpegs.contains;
import static dk.rrhub.madplan.service.TestJpegs.markersBeforeScan;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tjek og omkodning af uploadede billeder. Alle billeder laves i testen (farveforløb), ingen rigtige fotos. */
class JpegSanitizerTest {

    private static final int APP1 = 0xE1;
    private static final byte[] EOI = {(byte) 0xFF, (byte) 0xD9};

    private final JpegSanitizer sanitizer = new JpegSanitizer();

    // ---------- Gyldige billeder ----------

    @Test
    void gyldigJpegOmkodesOgBeholderStoerrelsen() {
        JpegSanitizer.CleanJpeg clean = sanitizer.sanitize(TestJpegs.jpeg(1200, 900));

        assertEquals(1200, clean.width());
        assertEquals(900, clean.height());
        assertTrue(JpegSanitizer.hasJpegSignature(clean.data()));
        BufferedImage stored = TestJpegs.read(clean.data());
        assertEquals(1200, stored.getWidth());
        assertEquals(900, stored.getHeight());
        assertTrue(clean.data().length < JpegSanitizer.MAX_BYTES);
    }

    @Test
    void praecis1600PixelsErTilladt() {
        JpegSanitizer.CleanJpeg clean = sanitizer.sanitize(TestJpegs.jpeg(1600, 40));
        assertEquals(1600, clean.width());
        assertEquals(40, clean.height());
    }

    @Test
    void graatoneJpegErTilladt() {
        JpegSanitizer.CleanJpeg clean = sanitizer.sanitize(TestJpegs.grayJpeg(300, 200));
        assertEquals(300, clean.width());
        assertEquals(200, TestJpegs.read(clean.data()).getHeight());
    }

    // ---------- Metadata fjernes ----------

    @Test
    void exifOgGpsFjernes() {
        byte[] withExif = TestJpegs.withExif(TestJpegs.jpeg(400, 300));
        // Forudsætning: testbilledet har faktisk en EXIF-blok
        assertTrue(markersBeforeScan(withExif).contains(APP1));
        assertTrue(contains(withExif, EXIF_SECRET.getBytes(StandardCharsets.ISO_8859_1)));

        byte[] stored = sanitizer.sanitize(withExif).data();

        List<Integer> markers = markersBeforeScan(stored);
        assertFalse(markers.contains(APP1), "APP1 (EXIF) skal være væk: " + markers);
        assertFalse(contains(stored, "Exif".getBytes(StandardCharsets.ISO_8859_1)));
        assertFalse(contains(stored, EXIF_SECRET.getBytes(StandardCharsets.ISO_8859_1)));
        // Kun skriverens egne markører: APP0 (JFIF), tabeller, SOF0 og SOS. Ingen kommentarer (FE) eller APPn
        for (int marker : markers) {
            assertTrue(marker == 0xE0 || marker == 0xDB || marker == 0xC4 || marker == 0xC0 || marker == 0xDA,
                    "Uventet markør " + Integer.toHexString(marker));
        }
    }

    @Test
    void dataEfterSlutmarkoerenFjernes() {
        byte[] hidden = "<?php skjult indhold ?>".getBytes(StandardCharsets.US_ASCII);
        byte[] polyglot = concat(TestJpegs.jpeg(200, 100), hidden);

        byte[] stored = sanitizer.sanitize(polyglot).data();

        assertFalse(contains(stored, hidden));
        byte[] tail = Arrays.copyOfRange(stored, stored.length - 2, stored.length);
        assertTrue(Arrays.equals(EOI, tail), "Filen skal slutte med EOI");
    }

    // ---------- 415: ikke en JPEG ----------

    @Test
    void pngGiver415() {
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(TestJpegs.png(100, 100)));
    }

    @Test
    void tekstForklaedtSomJpegGiver415() {
        byte[] text = "Dette er ikke et billede".getBytes(StandardCharsets.UTF_8);
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(text));
    }

    @Test
    void tekstEfterJpegSignaturenGiver415() {
        byte[] fake = concat(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0},
                "slet ikke en jpeg, bare tekst ".repeat(20).getBytes(StandardCharsets.UTF_8));
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(fake));
    }

    @Test
    void afkortetJpegGiver415() {
        byte[] full = TestJpegs.jpeg(300, 300);
        byte[] truncated = Arrays.copyOf(full, full.length / 2);
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(truncated));
    }

    @Test
    void jpegMedAritmetiskKodningGiver415MedDanskBesked() {
        // En gyldig JPEG-variant, som ImageIO ikke kan afkode ("Unsupported JPEG process")
        byte[] odd = TestJpegs.withSofMarker(TestJpegs.jpeg(64, 64), 0xC9);
        UnsupportedFormatException e = assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(odd));
        assertEquals(JpegSanitizer.UNREADABLE, e.getMessage());
    }

    @Test
    void cmykJpegOmkodesTilAlmindeligFarveJpeg() {
        JpegSanitizer.CleanJpeg clean = sanitizer.sanitize(TestJpegs.cmykJpeg(64, 48));

        assertEquals(64, clean.width());
        assertEquals(48, clean.height());
        BufferedImage stored = TestJpegs.read(clean.data());
        assertEquals(3, stored.getRaster().getNumBands());
    }

    // ---------- 415: CPU-bomber (afvises før afkodning) ----------

    @Test
    void progressivJpegMedMangeScansAfvisesHurtigt() {
        // 1600 x 1600 progressiv med 200 ekstra scans. Uden tjekket koster den ImageIO flere sekunder CPU.
        byte[] bomb = TestJpegs.withExtraScans(TestJpegs.progressiveJpeg(1600, 1600), 200);
        assertTrue(bomb.length < JpegSanitizer.MAX_BYTES, "Bomben skal være under 1 MB: " + bomb.length);
        assertTrue(TestJpegs.scanCount(bomb) > 200);

        UnsupportedFormatException e = assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(bomb)));
        assertEquals(JpegSanitizer.UNREADABLE, e.getMessage());
    }

    @Test
    void graensenErMaxScans() {
        byte[] progressive = TestJpegs.progressiveJpeg(64, 64);
        int scans = TestJpegs.scanCount(progressive);
        assertTrue(scans > 1 && scans <= JpegSanitizer.MAX_SCANS, "ImageIO's progressive: " + scans);

        byte[] atLimit = TestJpegs.withExtraScans(progressive, JpegSanitizer.MAX_SCANS - scans);
        byte[] overLimit = TestJpegs.withExtraScans(progressive, JpegSanitizer.MAX_SCANS - scans + 1);

        JpegSanitizer.checkStructure(atLimit);
        assertThrows(UnsupportedFormatException.class, () -> JpegSanitizer.checkStructure(overLimit));
    }

    @Test
    void almindeligeJpegerGaarGennemStrukturtjekket() {
        JpegSanitizer.checkStructure(TestJpegs.jpeg(1200, 900));
        JpegSanitizer.checkStructure(TestJpegs.progressiveJpeg(800, 600));
        JpegSanitizer.checkStructure(TestJpegs.grayJpeg(100, 100));
        JpegSanitizer.checkStructure(TestJpegs.cmykJpeg(32, 32));
        JpegSanitizer.checkStructure(TestJpegs.withExif(TestJpegs.jpeg(100, 100)));
        // Data efter EOI tjekkes ikke; de kommer ikke med i den nye JPEG
        JpegSanitizer.checkStructure(concat(TestJpegs.jpeg(50, 50), new byte[]{(byte) 0xFF, (byte) 0xDA, 0, 0}));
    }

    /** {@code SOI DQT EOI}: en strøm med kun en kvantiseringstabel, som ImageIO ville springe over. */
    private static byte[] tablesOnlyStream() {
        byte[] dqt = new byte[2 + 2 + 65];
        dqt[0] = (byte) 0xFF;
        dqt[1] = (byte) 0xDB;
        dqt[3] = 67; // længde: 2 + 1 (præcision/id) + 64 værdier
        Arrays.fill(dqt, 5, dqt.length, (byte) 1);
        return concat(new byte[]{(byte) 0xFF, (byte) 0xD8}, dqt, EOI);
    }

    @Test
    void tabelstroemForanEtAlmindeligtBilledeGiver415() {
        byte[] sneaky = concat(tablesOnlyStream(), TestJpegs.jpeg(100, 100));
        UnsupportedFormatException e = assertThrows(UnsupportedFormatException.class,
                () -> sanitizer.sanitize(sneaky));
        assertEquals(JpegSanitizer.UNREADABLE, e.getMessage());
    }

    @Test
    void tabelstroemForanEnScanbombeAfvisesHurtigt() {
        byte[] bomb = concat(tablesOnlyStream(),
                TestJpegs.withExtraScans(TestJpegs.progressiveJpeg(1600, 1600), 300));
        assertTrue(bomb.length < JpegSanitizer.MAX_BYTES, "Bomben skal være under 1 MB: " + bomb.length);

        assertTimeoutPreemptively(Duration.ofSeconds(2),
                () -> assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(bomb)));
    }

    @Test
    void soiMidtIFilenGiver415() {
        byte[] jpeg = TestJpegs.jpeg(64, 64);
        // FF D8 indsat lige efter den første SOI, før APP0
        byte[] midSoi = concat(Arrays.copyOf(jpeg, 2), new byte[]{(byte) 0xFF, (byte) 0xD8},
                Arrays.copyOfRange(jpeg, 2, jpeg.length));
        assertThrows(UnsupportedFormatException.class, () -> JpegSanitizer.checkStructure(midSoi));
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(midSoi));
    }

    @Test
    void billedeUdenScanEllerUdenEoiGiver415() {
        byte[] jpeg = TestJpegs.jpeg(64, 64);
        // Kun headeren frem til SOS og så EOI: SOF, men ingen scan
        int sos = indexOfMarker(jpeg, 0xDA);
        byte[] noScan = concat(Arrays.copyOf(jpeg, sos), EOI);
        assertThrows(UnsupportedFormatException.class, () -> JpegSanitizer.checkStructure(noScan));
        // Uden EOI
        byte[] noEoi = Arrays.copyOf(jpeg, jpeg.length - 2);
        assertThrows(UnsupportedFormatException.class, () -> JpegSanitizer.checkStructure(noEoi));
    }

    @Test
    void strukturtjekketGiverSlutningenAfBilledet() {
        byte[] jpeg = TestJpegs.jpeg(64, 64);
        assertEquals(jpeg.length, JpegSanitizer.checkStructure(jpeg));
        // En hel ekstra JPEG efter billedet når aldrig ImageIO
        byte[] twoImages = concat(jpeg, TestJpegs.withExtraScans(TestJpegs.progressiveJpeg(64, 64), 100));
        assertEquals(jpeg.length, JpegSanitizer.checkStructure(twoImages));
        assertEquals(64, sanitizer.sanitize(twoImages).width());
    }

    private static int indexOfMarker(byte[] jpeg, int marker) {
        for (int i = 0; i + 1 < jpeg.length; i++) {
            if ((jpeg[i] & 0xFF) == 0xFF && (jpeg[i + 1] & 0xFF) == marker) {
                return i;
            }
        }
        throw new IllegalArgumentException("Markøren findes ikke");
    }

    @Test
    void flereEndFireFarvekanalerGiver415() {
        byte[] five = TestJpegs.withComponentCount(TestJpegs.jpeg(64, 64), 5);
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(five));
        byte[] zero = TestJpegs.withComponentCount(TestJpegs.jpeg(64, 64), 0);
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(zero));
    }

    @Test
    void toBillederIEnFilGiver415() {
        byte[] twoFrames = TestJpegs.withSecondFrame(TestJpegs.jpeg(64, 64));
        assertThrows(UnsupportedFormatException.class, () -> JpegSanitizer.checkStructure(twoFrames));
    }

    @Test
    void ugyldigSegmentlaengdeGiver415() {
        byte[] bad = TestJpegs.jpeg(32, 32);
        bad[4] = 0;
        bad[5] = 1; // APP0 med længde 1
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(bad));
    }

    // ---------- 503: for mange på én gang ----------

    @Test
    void optagetServerGiver503OgFrigiverPladsen() throws InterruptedException {
        Semaphore permits = new Semaphore(1);
        JpegSanitizer busy = new JpegSanitizer(permits, Duration.ofMillis(20));
        permits.acquire();

        ServiceBusyException e = assertThrows(ServiceBusyException.class,
                () -> busy.sanitize(TestJpegs.jpeg(32, 32)));
        assertEquals(JpegSanitizer.BUSY, e.getMessage());

        permits.release();
        busy.sanitize(TestJpegs.jpeg(32, 32));
        // Også en fejl under afkodning giver pladsen tilbage
        assertThrows(UnsupportedFormatException.class,
                () -> busy.sanitize(TestJpegs.withSofMarker(TestJpegs.jpeg(32, 32), 0xC9)));
        assertEquals(1, permits.availablePermits());
    }

    @Test
    void ugyldigeFilerBrugerIngenPlads() {
        Semaphore permits = new Semaphore(0);
        JpegSanitizer none = new JpegSanitizer(permits, Duration.ZERO);
        // Afvises af de billige tjek, før der ventes på en plads
        assertThrows(UnsupportedFormatException.class, () -> none.sanitize(TestJpegs.png(10, 10)));
        assertThrows(UnsupportedFormatException.class,
                () -> none.sanitize(TestJpegs.withExtraScans(TestJpegs.progressiveJpeg(64, 64), 40)));
    }

    // ---------- 413: omkodet billede over 1 MB ----------

    @Test
    void forDetaljeretBilledeGiver413MedEgenBesked() {
        // Støj gemt med lav kvalitet: under 1 MB ind, men over 1 MB omkodet, også ved 0,7
        byte[] noise = TestJpegs.noiseJpeg(1600, 1600, 0.4f);
        assertTrue(noise.length < JpegSanitizer.MAX_BYTES, "Testfilen skal være under 1 MB: " + noise.length);

        TooLargeException e = assertThrows(TooLargeException.class, () -> sanitizer.sanitize(noise));
        assertEquals(JpegSanitizer.TOO_DETAILED, e.getMessage());
    }

    // ---------- 400: for mange pixels ----------

    @Test
    void over1600PixelsGiver400() {
        assertThrows(InvalidInputException.class, () -> sanitizer.sanitize(TestJpegs.jpeg(1601, 50)));
        assertThrows(InvalidInputException.class, () -> sanitizer.sanitize(TestJpegs.jpeg(50, 1601)));
    }

    @Test
    void dekompressionsbombeAfvisesUdFraHeaderen() {
        // En lille fil, der påstår at være 30000 x 30000 px (ca. 3,6 GB afkodet). Må aldrig afkodes.
        byte[] bomb = TestJpegs.withDeclaredSize(TestJpegs.jpeg(16, 16), 30000, 30000);
        assertTrue(bomb.length < 2000);

        InvalidInputException e = assertThrows(InvalidInputException.class, () -> sanitizer.sanitize(bomb));
        assertEquals("image", e.field());
    }

    // ---------- 413 og tom fil ----------

    @Test
    void over1MbGiver413() {
        byte[] big = new byte[JpegSanitizer.MAX_BYTES + 1];
        big[0] = (byte) 0xFF;
        big[1] = (byte) 0xD8;
        big[2] = (byte) 0xFF;
        assertThrows(TooLargeException.class, () -> sanitizer.sanitize(big));
    }

    @Test
    void tomFilGiver400() {
        assertThrows(InvalidInputException.class, () -> sanitizer.sanitize(new byte[0]));
        assertThrows(InvalidInputException.class, () -> sanitizer.sanitize(null));
    }
}
