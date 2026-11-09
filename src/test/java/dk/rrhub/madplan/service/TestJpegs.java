package dk.rrhub.madplan.service;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Testbilleder lavet i koden: farveforløb uden indhold, aldrig rigtige fotos. Plus værktøjer til at sætte en
 * EXIF-blok (APP1) ind i en JPEG og læse, hvilke markører en JPEG har.
 */
public final class TestJpegs {

    /** Står i den falske EXIF-blok, så en test kan se, at den er væk. */
    public static final String EXIF_SECRET = "GPS 0.0000N 0.0000E testkamera";

    private TestJpegs() {
    }

    /** En JPEG i farver med et forløb, så den ikke er triviel at komprimere. */
    public static byte[] jpeg(int width, int height) {
        return write(gradient(width, height, BufferedImage.TYPE_INT_RGB), "jpg");
    }

    /** En JPEG i gråtoner. */
    public static byte[] grayJpeg(int width, int height) {
        return write(gradient(width, height, BufferedImage.TYPE_BYTE_GRAY), "jpg");
    }

    public static byte[] png(int width, int height) {
        return write(gradient(width, height, BufferedImage.TYPE_INT_RGB), "png");
    }

    /** En JPEG med fire kanaler (CMYK), som fra et tryk-program. Java 21 kan læse den. */
    public static byte[] cmykJpeg(int width, int height) {
        WritableRaster raster = Raster.createInterleavedRaster(java.awt.image.DataBuffer.TYPE_BYTE, width, height,
                4, null);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                raster.setPixel(x, y, new int[]{x % 256, y % 256, (x + y) % 256, 40});
            }
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            writer.write(null, new IIOImage(raster, null, null), writer.getDefaultWriteParam());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** En progressiv JPEG (SOF2) med ImageIO's standardrækkefølge af scans (ca. 10). */
    public static byte[] progressiveJpeg(int width, int height) {
        return encode(gradient(width, height, BufferedImage.TYPE_INT_RGB), param -> param.setProgressiveMode(
                ImageWriteParam.MODE_DEFAULT));
    }

    /** Tilfældig støj (fast frø) gemt med lav kvalitet: lille fil, men stor, når den omkodes med høj kvalitet. */
    public static byte[] noiseJpeg(int width, int height, float quality) {
        Random random = new Random(42);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, random.nextInt(0x1000000));
            }
        }
        return encode(image, param -> {
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
        });
    }

    /**
     * En "CPU-bombe": den mindste scan (SOS-header plus komprimerede data) gentaget {@code extra} gange lige før EOI.
     * Filen er stadig lille, men hver scan skal afkodes for sig.
     */
    public static byte[] withExtraScans(byte[] jpeg, int extra) {
        List<int[]> scans = scans(jpeg);
        int[] smallest = scans.getFirst();
        for (int[] scan : scans) {
            if (scan[1] - scan[0] < smallest[1] - smallest[0]) {
                smallest = scan;
            }
        }
        byte[] scan = Arrays.copyOfRange(jpeg, smallest[0], smallest[1]);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(Arrays.copyOf(jpeg, jpeg.length - 2));
        for (int i = 0; i < extra; i++) {
            out.writeBytes(scan);
        }
        out.writeBytes(new byte[]{(byte) 0xFF, (byte) 0xD9});
        return out.toByteArray();
    }

    /** Antal SOS-markører i filen. */
    public static int scanCount(byte[] jpeg) {
        return scans(jpeg).size();
    }

    /** Ændrer antallet af farvekanaler i SOF-headeren (byte 9 i segmentet), uden at røre resten. */
    public static byte[] withComponentCount(byte[] jpeg, int components) {
        byte[] copy = jpeg.clone();
        int sof = sofOffset(copy);
        copy[sof + 9] = (byte) components;
        return copy;
    }

    /** Indsætter en kopi af SOF-segmentet lige efter det første: to billeder i én fil. */
    public static byte[] withSecondFrame(byte[] jpeg) {
        int sof = sofOffset(jpeg);
        int length = ((jpeg[sof + 2] & 0xFF) << 8) | (jpeg[sof + 3] & 0xFF);
        int end = sof + 2 + length;
        return concat(Arrays.copyOf(jpeg, end), Arrays.copyOfRange(jpeg, sof, end),
                Arrays.copyOfRange(jpeg, end, jpeg.length));
    }

    private static int sofOffset(byte[] jpeg) {
        int i = 2;
        while (i + 3 < jpeg.length) {
            int marker = jpeg[i + 1] & 0xFF;
            if (marker == 0xC0 || marker == 0xC1 || marker == 0xC2) {
                return i;
            }
            i += 2 + (((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF));
        }
        throw new IllegalArgumentException("Ingen SOF-markør");
    }

    /** [start, slut) for hver scan: fra FF DA til næste markør, der ikke hører til dataene. */
    private static List<int[]> scans(byte[] jpeg) {
        List<int[]> scans = new ArrayList<>();
        int i = 2;
        while (i + 3 < jpeg.length) {
            int marker = jpeg[i + 1] & 0xFF;
            if (marker == 0xD9) {
                break;
            }
            int end = i + 2 + (((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF));
            if (marker == 0xDA) {
                int j = end;
                while (j + 1 < jpeg.length) {
                    int next = jpeg[j + 1] & 0xFF;
                    if ((jpeg[j] & 0xFF) == 0xFF && next != 0x00 && (next < 0xD0 || next > 0xD7)) {
                        break;
                    }
                    j++;
                }
                scans.add(new int[]{i, j});
                i = j;
            } else {
                i = end;
            }
        }
        return scans;
    }

    private static byte[] encode(BufferedImage image, java.util.function.Consumer<ImageWriteParam> settings) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            settings.accept(param);
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    /** Sætter en APP1-blok ("Exif\0\0" + {@link #EXIF_SECRET}) ind lige efter SOI, som et kamera gør. */
    public static byte[] withExif(byte[] jpeg) {
        byte[] payload = concat("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1),
                EXIF_SECRET.getBytes(StandardCharsets.ISO_8859_1));
        int length = payload.length + 2;
        byte[] segment = concat(new byte[]{(byte) 0xFF, (byte) 0xE1, (byte) (length >> 8), (byte) length}, payload);
        return concat(Arrays.copyOfRange(jpeg, 0, 2), segment, Arrays.copyOfRange(jpeg, 2, jpeg.length));
    }

    /**
     * Ændrer bredde og højde i SOF-markøren, uden at røre pixeldata: en "bombe", der påstår at være kæmpestor.
     */
    public static byte[] withDeclaredSize(byte[] jpeg, int width, int height) {
        byte[] copy = jpeg.clone();
        int i = 2;
        while (i + 9 < copy.length) {
            int marker = copy[i + 1] & 0xFF;
            int length = ((copy[i + 2] & 0xFF) << 8) | (copy[i + 3] & 0xFF);
            if (marker >= 0xC0 && marker <= 0xC2) {
                copy[i + 5] = (byte) (height >> 8);
                copy[i + 6] = (byte) height;
                copy[i + 7] = (byte) (width >> 8);
                copy[i + 8] = (byte) width;
                return copy;
            }
            i += 2 + length;
        }
        throw new IllegalArgumentException("Ingen SOF-markør");
    }

    /**
     * Skifter SOF0 (baseline) ud med en anden SOF-markør, fx 0xC9 (aritmetisk kodning), som ImageIO's JPEG-læser
     * ikke understøtter. Resten af filen er uændret.
     */
    public static byte[] withSofMarker(byte[] jpeg, int marker) {
        byte[] copy = jpeg.clone();
        int i = 2;
        while (i + 3 < copy.length) {
            if ((copy[i + 1] & 0xFF) == 0xC0) {
                copy[i + 1] = (byte) marker;
                return copy;
            }
            i += 2 + (((copy[i + 2] & 0xFF) << 8) | (copy[i + 3] & 0xFF));
        }
        throw new IllegalArgumentException("Ingen SOF0-markør");
    }

    /** Markørerne (fx 0xE0 for APP0, 0xE1 for APP1/EXIF) fra SOI frem til SOS, hvor billeddata begynder. */
    public static List<Integer> markersBeforeScan(byte[] jpeg) {
        List<Integer> markers = new ArrayList<>();
        int i = 2;
        while (i + 3 < jpeg.length) {
            if ((jpeg[i] & 0xFF) != 0xFF) {
                throw new IllegalArgumentException("Ikke en markør ved " + i);
            }
            int marker = jpeg[i + 1] & 0xFF;
            markers.add(marker);
            if (marker == 0xDA) {
                return markers;
            }
            int length = ((jpeg[i + 2] & 0xFF) << 8) | (jpeg[i + 3] & 0xFF);
            i += 2 + length;
        }
        return markers;
    }

    /** True, hvis {@code needle} står et sted i {@code data}. */
    public static boolean contains(byte[] data, byte[] needle) {
        outer:
        for (int i = 0; i <= data.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /** Læser billedet med ImageIO (til at tjekke størrelsen på det gemte). */
    public static BufferedImage read(byte[] data) {
        try {
            return ImageIO.read(new ByteArrayInputStream(data));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private static BufferedImage gradient(int width, int height, int type) {
        BufferedImage image = new BufferedImage(width, height, type);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = (x * 255) / Math.max(1, width - 1);
                int g = (y * 255) / Math.max(1, height - 1);
                image.setRGB(x, y, (r << 16) | (g << 8) | 0x80);
            }
        }
        return image;
    }

    private static byte[] write(BufferedImage image, String format) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, format, out)) {
                throw new IllegalStateException("Ingen skriver til " + format);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
