package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.ServiceBusyException;
import dk.rrhub.core.exception.TooLargeException;
import dk.rrhub.core.exception.UnsupportedFormatException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Tjekker et uploadet billede og omkoder det til en ny JPEG. Serveren stoler ikke på browseren (se "Billedet" i
 * plan-v1): hverken Content-Type eller filnavn bruges, kun selve indholdet.
 *
 * <ol>
 *   <li>Højst {@link #MAX_BYTES} (413). Spring stopper større filer før, se application.properties.</li>
 *   <li>Filen skal starte med JPEG-signaturen FF D8 FF, ellers 415. En PNG eller en tekstfil med .jpg afvises her.</li>
 *   <li>Filens opbygning gennemgås lineært, før ImageIO får den ({@link #checkStructure}): højst
 *       {@link #MAX_SCANS} scans (SOS), ét billede (SOF) og højst 4 farvekanaler, ellers 415. En progressiv JPEG
 *       med tusindvis af scans koster ellers ImageIO ca. 20 ms pr. scan, dvs. op til en halv time CPU for én fil
 *       på 1 MB (en "CPU-bombe"). Almindelige billeder har 1 scan (baseline) eller ca. 10 (progressiv).</li>
 *   <li>Bredde og højde læses fra JPEG-headeren, før billedet afkodes, og en side over {@link #MAX_SIDE} px giver
 *       400. Det beskytter mod dekompressionsbomber: en lille fil, der påstår at være fx 30000 x 30000 px, bliver
 *       aldrig pakket ud i hukommelsen. Et godkendt billede fylder højst 1600 x 1600 x 4 byte (ca. 10 MB).</li>
 *   <li>Billedet afkodes med ImageIO's JPEG-læser. Kan den ikke læse det (fx aritmetisk kodning, en ødelagt
 *       eller afkortet fil, eller tekst efter signaturen), giver det 415. CMYK kan Java 21 læse; det bliver til RGB.</li>
 *   <li>Pixlerne gemmes som en helt ny JPEG ({@link #QUALITY}). Kun pixlerne kommer med, så EXIF, GPS,
 *       kommentarer, miniaturer og data efter slutmarkøren forsvinder.</li>
 * </ol>
 *
 * Alt sker i hukommelsen (MemoryCache-streams), så ImageIO aldrig skriver midlertidige filer.
 *
 * Afkodning og omkodning bruger CPU og op til ca. 20 MB hukommelse pr. billede. Højst {@link #MAX_PARALLEL} sker
 * derfor på én gang. De næste venter op til {@link #MAX_WAIT}, og ellers giver det 503 "prøv igen om lidt". At vente
 * lidt klarer den almindelige situation (to, der gemmer samtidig), mens 503 sikrer, at mange samtidige uploads
 * ikke hober sig op som ventende tråde og optager hele serveren.
 */
@Component
public class JpegSanitizer {

    /** 1 MB, samme grænse som spring.servlet.multipart.max-file-size og CHECK i schema.sql. */
    public static final int MAX_BYTES = 1024 * 1024;

    /** Længste tilladte side. Browseren skalerer til 1200 px, så der er god plads. */
    public static final int MAX_SIDE = 1600;

    /**
     * Kvaliteten ved omkodning. Browseren sender kvalitet 0,8, og en ny omkodning taber lidt hver gang, så serveren
     * bruger lidt højere kvalitet. Et billede på 1200 px fylder typisk 150-350 KB.
     */
    static final float QUALITY = 0.85f;

    /** Bruges kun, hvis et meget detaljeret billede bliver over 1 MB ved {@link #QUALITY}. */
    static final float FALLBACK_QUALITY = 0.7f;

    /** Flere scans end dette afvises. Progressive JPEG'er fra almindelige programmer har ca. 10. */
    static final int MAX_SCANS = 32;

    /** Antal billeder, der må afkodes og omkodes på samme tid. */
    static final int MAX_PARALLEL = 2;

    /** Så længe venter en upload på en ledig plads, før den får 503. */
    static final Duration MAX_WAIT = Duration.ofSeconds(5);

    static final String TOO_LARGE = "Billedet er for stort. Det må højst fylde 1 MB.";
    static final String TOO_DETAILED = "Billedet er for detaljeret til at blive gemt. Prøv et mindre billede.";
    static final String BUSY = "Serveren er ved at gemme andre billeder. Prøv igen om lidt.";
    static final String NOT_JPEG = "Filen er ikke et JPEG-billede.";
    static final String UNREADABLE = "Billedet kunne ikke læses. Gem det som et almindeligt JPEG-billede, og prøv igen.";
    static final String TOO_WIDE = "Billedet er for stort. Den længste side må højst være 1600 pixels.";
    static final String EMPTY = "Vælg et billede.";

    private static final Logger log = LoggerFactory.getLogger(JpegSanitizer.class);

    /** Den nye JPEG og dens størrelse i pixels. */
    public record CleanJpeg(byte[] data, int width, int height) {
    }

    private final Semaphore permits;
    private final Duration maxWait;

    public JpegSanitizer() {
        this(new Semaphore(MAX_PARALLEL), MAX_WAIT);
    }

    /** Til tests, der skal se, hvad der sker, når alle pladser er optaget. */
    JpegSanitizer(Semaphore permits, Duration maxWait) {
        this.permits = permits;
        this.maxWait = maxWait;
    }

    /**
     * @throws InvalidInputException       (400) hvis filen er tom, eller en side er over 1600 px
     * @throws TooLargeException           (413) hvis filen er over 1 MB
     * @throws UnsupportedFormatException  (415) hvis indholdet ikke er en JPEG, ImageIO kan læse
     * @throws ServiceBusyException        (503) hvis serveren allerede omkoder {@link #MAX_PARALLEL} billeder
     */
    public CleanJpeg sanitize(byte[] input) {
        if (input == null || input.length == 0) {
            throw new InvalidInputException("image", EMPTY);
        }
        if (input.length > MAX_BYTES) {
            throw new TooLargeException(TOO_LARGE);
        }
        if (!hasJpegSignature(input)) {
            throw new UnsupportedFormatException(NOT_JPEG);
        }
        int imageEnd = checkStructure(input);
        // ImageIO får kun det ene billede frem til EOI, aldrig noget efter det
        byte[] image0 = imageEnd == input.length ? input : Arrays.copyOf(input, imageEnd);
        acquire();
        try {
            BufferedImage image = pixelsOnly(decode(image0));
            byte[] output = encode(image, QUALITY);
            if (output.length > MAX_BYTES) {
                output = encode(image, FALLBACK_QUALITY);
            }
            if (output.length > MAX_BYTES) {
                // Filen var under 1 MB, men den nye JPEG bliver større (fx meget støj i billedet)
                throw new TooLargeException(TOO_DETAILED);
            }
            return new CleanJpeg(output, image.getWidth(), image.getHeight());
        } finally {
            permits.release();
        }
    }

    private void acquire() {
        boolean acquired;
        try {
            acquired = permits.tryAcquire(maxWait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            acquired = false;
        }
        if (!acquired) {
            log.info("Billede afvist med 503: {} omkodninger i gang", MAX_PARALLEL);
            throw new ServiceBusyException(BUSY);
        }
    }

    /**
     * Gennemgår markørerne fra SOI til EOI én gang, uden at afkode noget, og afviser filer, der ville koste ImageIO
     * urimelig meget CPU: flere end {@link #MAX_SCANS} scans (SOS), mere end ét billede (SOF) eller flere end 4
     * farvekanaler. Segmenter springes over ud fra deres længde. Efter en SOS følger komprimerede data, hvor FF 00
     * (et FF-tegn i dataene) og FF D0-D7 (restart-markører) hører til dataene; den næste FF xx er en ny markør.
     * Kører lineært i filens længde.
     *
     * Filen skal være præcis ét helt billede: ét SOF og mindst én SOS før en EOI. Data efter EOI
     * ignoreres, og {@link #sanitize} giver kun ImageIO bytes frem til EOI. Det lukker et hul: ImageIO's JPEG-læser
     * opfatter en første strøm uden SOF (fx {@code SOI DQT EOI}) som "kun tabeller" og afkoder den næste strøm som
     * billedet. Uden reglen kunne en bombe gemme sig bag sådan en strøm. En SOI midt i filen afvises også.
     *
     * @return positionen lige efter billedets EOI
     * @throws UnsupportedFormatException (415) hvis filen er for kompleks, ufuldstændig eller ikke kan gennemgås
     */
    static int checkStructure(byte[] data) {
        int frames = 0;
        int scans = 0;
        int i = 2; // efter SOI
        while (i < data.length) {
            if ((data[i] & 0xFF) != 0xFF) {
                throw unreadable("Forventede en markør ved " + i);
            }
            // Ekstra FF foran en markør er fyld og tilladt
            while (i + 1 < data.length && (data[i + 1] & 0xFF) == 0xFF) {
                i++;
            }
            if (i + 1 >= data.length) {
                break; // afkortet
            }
            int marker = data[i + 1] & 0xFF;
            if (marker == 0xD9) {
                if (frames != 1 || scans < 1) {
                    throw unreadable("EOI uden et helt billede (SOF " + frames + ", SOS " + scans + ")");
                }
                return i + 2;
            }
            if (marker == 0xD8) {
                throw unreadable("SOI midt i filen");
            }
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2; // markører uden længde
                continue;
            }
            if (i + 3 >= data.length) {
                break; // afkortet
            }
            int length = ((data[i + 2] & 0xFF) << 8) | (data[i + 3] & 0xFF);
            if (length < 2) {
                throw unreadable("Ugyldig segmentlængde");
            }
            int end = i + 2 + length;
            if (isStartOfFrame(marker)) {
                frames++;
                if (frames > 1) {
                    throw unreadable("Mere end ét billede (SOF)");
                }
                int components = i + 9 < data.length ? data[i + 9] & 0xFF : 0;
                if (length < 8 || components < 1 || components > 4) {
                    throw unreadable("Ugyldigt antal farvekanaler: " + components);
                }
            }
            if (marker == 0xDA) {
                if (frames == 0) {
                    throw unreadable("SOS før SOF");
                }
                scans++;
                if (scans > MAX_SCANS) {
                    throw unreadable("Over " + MAX_SCANS + " scans");
                }
                i = skipEntropyCodedData(data, end);
            } else {
                i = end;
            }
        }
        // Filen sluttede uden EOI (afkortet, eller et segment peger ud over filen)
        throw unreadable("Ingen EOI");
    }

    /** Positionen for den næste markør efter komprimerede data, eller filens længde. */
    private static int skipEntropyCodedData(byte[] data, int start) {
        int i = start;
        while (i + 1 < data.length) {
            if ((data[i] & 0xFF) == 0xFF) {
                int next = data[i + 1] & 0xFF;
                if (next == 0x00 || (next >= 0xD0 && next <= 0xD7)) {
                    i += 2;
                    continue;
                }
                if (next != 0xFF) {
                    return i;
                }
            }
            i++;
        }
        return data.length;
    }

    /** SOF0-SOF15 undtagen DHT (C4), JPG (C8) og DAC (CC). */
    private static boolean isStartOfFrame(int marker) {
        return marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC;
    }

    private static UnsupportedFormatException unreadable(String reason) {
        log.info("JPEG afvist før afkodning: {}", reason);
        return new UnsupportedFormatException(UNREADABLE);
    }

    /** SOI-markøren (FF D8) efterfulgt af starten på næste markør (FF). */
    static boolean hasJpegSignature(byte[] data) {
        return data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF;
    }

    private static BufferedImage decode(byte[] input) {
        ImageReader reader = jpegReader();
        List<String> warnings = new ArrayList<>();
        reader.addIIOReadWarningListener((source, warning) -> warnings.add(warning));
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            // Kun fremad, og metadata (EXIF, ICC, kommentarer) læses ikke
            reader.setInput(in, true, true);
            // Læser kun headeren frem til SOF-markøren, ikke pixlerne
            int width = reader.getWidth(0);
            int height = reader.getHeight(0);
            if (width > MAX_SIDE || height > MAX_SIDE) {
                throw new InvalidInputException("image", TOO_WIDE);
            }
            BufferedImage image = reader.read(0);
            // Fx "Premature end of JPEG file": ImageIO giver et halvt gråt billede i stedet for en fejl
            if (!warnings.isEmpty()) {
                log.info("JPEG afvist, ImageIO advarede: {}", warnings.getFirst());
                throw new UnsupportedFormatException(UNREADABLE);
            }
            return image;
        } catch (InvalidInputException | UnsupportedFormatException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            // IIOException (fx "Unsupported JPEG process") eller en af ImageIO's RuntimeExceptions ved
            // ødelagte data. Kun klassens navn logges, aldrig indholdet.
            log.info("JPEG kunne ikke afkodes: {}", e.getClass().getSimpleName());
            throw new UnsupportedFormatException(UNREADABLE, e);
        } finally {
            reader.dispose();
        }
    }

    /**
     * ImageIO's JPEG-læser giver normalt 3BYTE_BGR (farve) eller BYTE_GRAY (gråtoner), som skrives direkte. Andre
     * typer, fx CMYK, tegnes over i et almindeligt RGB-billede, så skriveren altid får tre kanaler uden alfa.
     */
    private static BufferedImage pixelsOnly(BufferedImage image) {
        int type = image.getType();
        if (type == BufferedImage.TYPE_3BYTE_BGR || type == BufferedImage.TYPE_INT_RGB
                || type == BufferedImage.TYPE_BYTE_GRAY) {
            return image;
        }
        BufferedImage rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    /** En ny baseline-JPEG med standard-JFIF-header og intet andet. */
    static byte[] encode(BufferedImage image, float quality) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = new MemoryCacheImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            // Ingen metadata ind: skriveren laver kun sin egen JFIF-header (APP0)
            writer.write(null, new IIOImage(image, null, null), param);
        } catch (IOException e) {
            throw new IllegalStateException("JPEG kunne ikke skrives", e);
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private static ImageReader jpegReader() {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
        if (!readers.hasNext()) {
            throw new IllegalStateException("Ingen JPEG-læser i ImageIO");
        }
        return readers.next();
    }
}
