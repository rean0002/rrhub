package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.TooLargeException;
import dk.rrhub.core.exception.UnsupportedFormatException;
import org.junit.jupiter.api.Test;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import static dk.rrhub.madplan.service.TestJpegs.concat;
import static dk.rrhub.madplan.service.TestJpegs.contains;
import static dk.rrhub.madplan.service.TestJpegs.markersBeforeScan;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Grænseværdier og fjendtlige filer til JpegSanitizer (QA, trin 6d). Alle billeder laves i testen, ingen rigtige fotos.
 */
class JpegSanitizerEdgeCaseTest {

    private static final int SOF0 = 0xC0;
    private static final int SOF2 = 0xC2;
    private static final int APP1 = 0xE1;
    private static final int COM = 0xFE;

    private final JpegSanitizer sanitizer = new JpegSanitizer();

    // ---------- 1 MB-grænsen med en gyldig JPEG ----------

    @Test
    void praecis1MbGyldigJpegErTilladt() {
        byte[] exact = padWithComments(TestJpegs.jpeg(300, 200), JpegSanitizer.MAX_BYTES);
        assertEquals(JpegSanitizer.MAX_BYTES, exact.length);

        JpegSanitizer.CleanJpeg clean = assertDoesNotThrow(() -> sanitizer.sanitize(exact));

        assertFalse(markersBeforeScan(clean.data()).contains(COM));
    }

    @Test
    void enByteOver1MbGyldigJpegGiver413() {
        byte[] over = padWithComments(TestJpegs.jpeg(300, 200), JpegSanitizer.MAX_BYTES + 1);
        assertThrows(TooLargeException.class, () -> sanitizer.sanitize(over));
    }

    // ---------- Formater ----------

    @Test
    void progressivJpegErTilladtOgGemmesSomBaseline() {
        byte[] progressive = progressiveJpeg(400, 300);
        assertTrue(markersBeforeScan(progressive).contains(SOF2));

        JpegSanitizer.CleanJpeg clean = sanitizer.sanitize(progressive);

        List<Integer> markers = markersBeforeScan(clean.data());
        assertTrue(markers.contains(SOF0));
        assertFalse(markers.contains(SOF2));
        assertEquals(400, clean.width());
        assertEquals(300, clean.height());
    }

    @Test
    void enPixelErTilladt() {
        JpegSanitizer.CleanJpeg clean = sanitizer.sanitize(TestJpegs.jpeg(1, 1));
        assertEquals(1, clean.width());
        assertEquals(1, clean.height());
    }

    // ---------- Headere, der lyver ----------

    @Test
    void headerDerPaastaarTilladtStoerrelseMenDataPasserIkkeGiver415() {
        // Påstår 1600 x 1600 (inden for grænsen), men pixeldata er til 300 x 200: ufuldstændig fil
        byte[] lying = TestJpegs.withDeclaredSize(TestJpegs.jpeg(300, 200), 1600, 1600);
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(lying));
    }

    @Test
    void headerMedNulPixelsGiver415() {
        byte[] zero = TestJpegs.withDeclaredSize(TestJpegs.jpeg(300, 200), 0, 0);
        assertThrows(UnsupportedFormatException.class, () -> sanitizer.sanitize(zero));
    }

    // ---------- Metadata og skjult indhold ----------

    @Test
    void kommentarOgXmpFjernes() {
        byte[] xmp = segment(APP1, concat("http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.ISO_8859_1),
                "<x:xmpmeta>QA-XMP-GPS</x:xmpmeta>".getBytes(StandardCharsets.ISO_8859_1)));
        byte[] comment = segment(COM, "QA-KOMMENTAR".getBytes(StandardCharsets.ISO_8859_1));
        byte[] jpeg = TestJpegs.jpeg(200, 100);
        byte[] withMeta = concat(Arrays.copyOf(jpeg, 2), xmp, comment, Arrays.copyOfRange(jpeg, 2, jpeg.length));

        byte[] stored = sanitizer.sanitize(withMeta).data();

        List<Integer> markers = markersBeforeScan(stored);
        assertFalse(markers.contains(APP1));
        assertFalse(markers.contains(COM));
        assertFalse(contains(stored, "QA-XMP-GPS".getBytes(StandardCharsets.ISO_8859_1)));
        assertFalse(contains(stored, "QA-KOMMENTAR".getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    void polyglotMedZipOgHtmlEfterBilledetRenses() {
        byte[] zip = concat(new byte[]{'P', 'K', 3, 4}, "evil.html".getBytes(StandardCharsets.ISO_8859_1),
                new byte[]{'P', 'K', 5, 6, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        byte[] html = "<html><script>alert('QA')</script></html>".getBytes(StandardCharsets.ISO_8859_1);
        byte[] polyglot = concat(TestJpegs.jpeg(200, 100), zip, html);

        byte[] stored = sanitizer.sanitize(polyglot).data();

        assertFalse(contains(stored, new byte[]{'P', 'K', 3, 4}));
        assertFalse(contains(stored, "<script".getBytes(StandardCharsets.ISO_8859_1)));
        assertEquals((byte) 0xD9, stored[stored.length - 1]);
        assertEquals((byte) 0xFF, stored[stored.length - 2]);
    }

    // ---------- Hjælpere ----------

    private static byte[] segment(int marker, byte[] payload) {
        int length = payload.length + 2;
        return concat(new byte[]{(byte) 0xFF, (byte) marker, (byte) (length >> 8), (byte) length}, payload);
    }

    /** Fylder en gyldig JPEG op til præcis {@code total} bytes med kommentarsegmenter (COM) lige efter SOI. */
    private static byte[] padWithComments(byte[] jpeg, int total) {
        ByteArrayOutputStream padding = new ByteArrayOutputStream();
        int need = total - jpeg.length;
        while (need > 0) {
            int size = Math.min(need, 65537); // et segment er højst 2 + 65535 bytes
            if (need - size > 0 && need - size < 5) {
                size -= 5; // et segment er mindst 4 bytes
            }
            byte[] payload = new byte[size - 4];
            Arrays.fill(payload, (byte) 'x');
            padding.writeBytes(segment(COM, payload));
            need -= size;
        }
        byte[] padded = concat(Arrays.copyOf(jpeg, 2), padding.toByteArray(),
                Arrays.copyOfRange(jpeg, 2, jpeg.length));
        assertEquals(total, padded.length);
        return padded;
    }

    private static byte[] progressiveJpeg(int width, int height) {
        BufferedImage image = TestJpegs.read(TestJpegs.jpeg(width, height));
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }
}
