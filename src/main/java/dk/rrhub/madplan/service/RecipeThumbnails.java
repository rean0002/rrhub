package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ServiceBusyException;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Små udgaver af rettenes billeder til opskriftslisten og ugeplanen ({@code ?size=thumb}).
 *
 * Kortene og felterne er højst ca. 230 CSS-pixels brede (to kort pr. række på en telefon), så {@link #MAX_SIDE}
 * px dækker skærme med dobbelt opløsning. Et billede på 1200 px (150-450 KB) bliver typisk 25-50 KB.
 *
 * Der gemmes intet i databasen: den lille udgave laves, første gang den bedes om, og huskes i hukommelsen i en
 * LRU-liste med højst {@link #CAPACITY} billeder (ca. 3 MB), nøglet på opskrift og billedets version. Et nyt billede
 * får en ny version, så en gammel lille udgave aldrig vises; den forsvinder af sig selv fra listen. Efter en
 * genstart laves de igen. Kalderen ({@link RecipeImageService}) har allerede tjekket husstanden.
 *
 * Billederne i databasen er allerede tjekket og omkodet af {@link JpegSanitizer} (højst 1600 px), så de er sikre
 * at afkode. Højst {@link #MAX_PARALLEL} skaleres på én gang; ellers ventes der lidt og derefter 503.
 */
@Component
public class RecipeThumbnails {

    /** Længste side i pixels. */
    public static final int MAX_SIDE = 480;
    static final float QUALITY = 0.75f;
    static final int CAPACITY = 64;
    static final int MAX_PARALLEL = 2;
    static final Duration MAX_WAIT = Duration.ofSeconds(5);
    static final String BUSY = "Serveren har travlt med andre billeder. Prøv igen om lidt.";

    record Key(int recipeId, long version) {
    }

    private final Map<Key, byte[]> cache = new LinkedHashMap<>(CAPACITY, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, byte[]> eldest) {
            return size() > CAPACITY;
        }
    };
    private final Semaphore permits;
    private final Duration maxWait;

    public RecipeThumbnails() {
        this(new Semaphore(MAX_PARALLEL), MAX_WAIT);
    }

    /** Til tests, der skal se, hvad der sker, når alle pladser er optaget. */
    RecipeThumbnails(Semaphore permits, Duration maxWait) {
        this.permits = permits;
        this.maxWait = maxWait;
    }

    /** Den lille udgave fra hukommelsen, eller null. */
    public byte[] cached(int recipeId, long version) {
        synchronized (cache) {
            return cache.get(new Key(recipeId, version));
        }
    }

    /**
     * Den lille udgave af billedet. {@code fullImage} kaldes kun, hvis den ikke allerede er i hukommelsen.
     *
     * @throws ServiceBusyException (503) hvis serveren allerede skalerer {@link #MAX_PARALLEL} billeder for længe
     */
    public byte[] thumbnail(int recipeId, long version, Supplier<byte[]> fullImage) {
        byte[] hit = cached(recipeId, version);
        if (hit != null) {
            return hit;
        }
        byte[] thumb = scale(fullImage.get());
        synchronized (cache) {
            cache.put(new Key(recipeId, version), thumb);
        }
        return thumb;
    }

    int size() {
        synchronized (cache) {
            return cache.size();
        }
    }

    /** Skalerer til højst {@link #MAX_SIDE} px. Et billede, der allerede er så lille, sendes uændret. */
    byte[] scale(byte[] jpeg) {
        acquire();
        ImageReader reader = jpegReader();
        // Kun i hukommelsen (ingen midlertidige filer), kun fremad, og metadata læses ikke
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg))) {
            reader.setInput(in, true, true);
            // Størrelsen fra headeren, før pixlerne pakkes ud
            int sourceWidth = reader.getWidth(0);
            int sourceHeight = reader.getHeight(0);
            if (sourceWidth > JpegSanitizer.MAX_SIDE || sourceHeight > JpegSanitizer.MAX_SIDE) {
                // Kan ikke ske for billeder, JpegSanitizer har gemt
                throw new IllegalStateException("Billedet i databasen er større end tilladt");
            }
            int longest = Math.max(sourceWidth, sourceHeight);
            if (longest <= MAX_SIDE) {
                return jpeg;
            }
            double scale = (double) MAX_SIDE / longest;
            int width = Math.max(1, (int) Math.round(sourceWidth * scale));
            int height = Math.max(1, (int) Math.round(sourceHeight * scale));
            return JpegSanitizer.encode(resize(reader.read(0), width, height), QUALITY);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            reader.dispose();
            permits.release();
        }
    }

    private static ImageReader jpegReader() {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
        if (!readers.hasNext()) {
            throw new IllegalStateException("Ingen JPEG-læser i ImageIO");
        }
        return readers.next();
    }

    /**
     * Halverer, til billedet er under det dobbelte af målet, og skalerer så det sidste stykke (skarpere end ét spring).
     * Hver tegning laver et nyt RGB-billede, så farve (BGR) og gråtoner fra ImageIO bliver til RGB undervejs.
     */
    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage current = source;
        while (current.getWidth() / 2 >= width && current.getHeight() / 2 >= height) {
            current = draw(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        return draw(current, width, height);
    }

    private static BufferedImage draw(BufferedImage source, int width, int height) {
        BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = target.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return target;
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
            throw new ServiceBusyException(BUSY);
        }
    }
}
