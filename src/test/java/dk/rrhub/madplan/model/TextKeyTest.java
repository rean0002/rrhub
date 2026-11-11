package dk.rrhub.madplan.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Nøglen for ukendte navne på indkøbslisten. */
class TextKeyTest {

    @Test
    void storeOgSmåBogstaverOgMellemrumErLigegyldige() {
        assertEquals("fiske sauce", TextKey.of("  Fiske   SAUCE "));
        assertEquals(TextKey.of("Æbler"), TextKey.of("æBLER"));
        assertNull(TextKey.of(null));
    }

    @Test
    void græskSlutSigmaOgTyskSsGiverSammeNøgle() {
        // Javas toLowerCase gør "ΟΔΟΣ" til "οδος", men "οδοσ" forbliver "οδοσ"; PostgreSQLs lower() gør begge til "οδοσ"
        assertEquals(TextKey.of("ΟΔΟΣ"), TextKey.of("οδοσ"));
        assertEquals(TextKey.of("Straße"), TextKey.of("STRASSE"));
    }

    @Test
    void tyrkiskIMedPrikErEnStabilNøgle() {
        // Nøglen regnes kun i Java og gemmes, så det afgørende er, at den samme tekst altid giver den samme nøgle
        assertEquals(TextKey.of("İçli köfte"), TextKey.of("İÇLI KÖFTE"));
        assertNotEquals(TextKey.of("İçli"), TextKey.of("Icli"));
    }

    @Test
    void fuldbreddeTegnNormaliseres() {
        assertEquals(TextKey.of("tofu"), TextKey.of("ｔｏｆｕ"));
    }
}
