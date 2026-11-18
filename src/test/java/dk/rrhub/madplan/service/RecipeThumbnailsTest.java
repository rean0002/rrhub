package dk.rrhub.madplan.service;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Den lille udgave: størrelse, JPEG, og LRU-listen i hukommelsen. Testbillederne er farveforløb fra TestJpegs. */
class RecipeThumbnailsTest {

    private final RecipeThumbnails thumbnails = new RecipeThumbnails();

    private static BufferedImage read(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    @Test
    void liggendeOgStaaendeBilledeFaarLaengsteSide480() throws IOException {
        BufferedImage wide = read(thumbnails.scale(TestJpegs.jpeg(1200, 900)));
        assertThat(wide.getWidth()).isEqualTo(480);
        assertThat(wide.getHeight()).isEqualTo(360);
        BufferedImage tall = read(thumbnails.scale(TestJpegs.jpeg(900, 1200)));
        assertThat(tall.getWidth()).isEqualTo(360);
        assertThat(tall.getHeight()).isEqualTo(480);
    }

    @Test
    void denLilleUdgaveErEnJpegOgMegetMindre() {
        byte[] full = TestJpegs.jpeg(1200, 900);
        byte[] thumb = thumbnails.scale(full);
        assertThat(JpegSanitizer.hasJpegSignature(thumb)).isTrue();
        assertThat(thumb.length).isLessThan(full.length / 3);
    }

    @Test
    void etBilledeDerAlleredeErLilleSendesUaendret() {
        byte[] small = TestJpegs.jpeg(400, 300);
        assertThat(thumbnails.scale(small)).isSameAs(small);
    }

    @Test
    void sammeVersionHuskesOgEnNyVersionLavesForfra() {
        AtomicInteger loads = new AtomicInteger();
        byte[] full = TestJpegs.jpeg(800, 600);
        byte[] first = thumbnails.thumbnail(1, 100L, () -> { loads.incrementAndGet(); return full; });
        byte[] again = thumbnails.thumbnail(1, 100L, () -> { loads.incrementAndGet(); return full; });
        assertThat(again).isSameAs(first);
        assertThat(loads).hasValue(1);

        thumbnails.thumbnail(1, 200L, () -> { loads.incrementAndGet(); return full; });
        assertThat(loads).hasValue(2);
        assertThat(thumbnails.cached(1, 100L)).isNotNull();
        assertThat(thumbnails.cached(2, 100L)).isNull();
    }

    @Test
    void lruListenHolderHoejst64OgGlemmerDenMindstBrugte() {
        byte[] small = TestJpegs.jpeg(40, 30); // under 480 px: gemmes uændret, så testen er hurtig
        for (int id = 1; id <= RecipeThumbnails.CAPACITY; id++) {
            thumbnails.thumbnail(id, 1L, () -> small);
        }
        // Nr. 1 bruges igen, så nr. 2 er den mindst brugte
        assertThat(thumbnails.cached(1, 1L)).isNotNull();
        thumbnails.thumbnail(1000, 1L, () -> small);
        assertThat(thumbnails.size()).isEqualTo(RecipeThumbnails.CAPACITY);
        assertThat(thumbnails.cached(1, 1L)).isNotNull();
        assertThat(thumbnails.cached(2, 1L)).isNull();
        assertThat(thumbnails.cached(1000, 1L)).isNotNull();
    }

    @Test
    void graatoneBilledeBliverEnLilleFarveJpeg() throws IOException {
        BufferedImage thumb = read(thumbnails.scale(TestJpegs.grayJpeg(1200, 900)));
        assertThat(thumb.getWidth()).isEqualTo(480);
        assertThat(thumb.getHeight()).isEqualTo(360);
    }

    @Test
    void optagetGiver503EfterVentetiden() {
        RecipeThumbnails busy = new RecipeThumbnails(new java.util.concurrent.Semaphore(0),
                java.time.Duration.ofMillis(20));
        byte[] full = TestJpegs.jpeg(800, 600);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> busy.thumbnail(1, 1L, () -> full))
                .isInstanceOf(dk.rrhub.core.exception.ServiceBusyException.class)
                .hasMessage(RecipeThumbnails.BUSY);
        assertThat(busy.size()).isZero();
    }

    @Test
    void etForStortBilledeIDatabasenAfvisesFoerAfkodning() {
        byte[] huge = TestJpegs.jpeg(JpegSanitizer.MAX_SIDE + 1, 10);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> thumbnails.scale(huge))
                .isInstanceOf(IllegalStateException.class);
    }
}
