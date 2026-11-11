package dk.rrhub.madplan.model;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Nøglen for en ukendt ingrediens på indkøbslisten: to navne med samme nøgle bliver én linje. Bruges både af
 * ShoppingListCalculator (sammenlægning), ShoppingListMerger (fletning) og som kolonnen
 * {@code shopping_list_line.text_key}, som det unikke indeks står på.
 *
 * <p>Nøglen regnes kun ud i Java og gemmes, så databasen aldrig selv laver små bogstaver. Ellers kunne Javas
 * {@code toLowerCase} og PostgreSQLs {@code lower()} være uenige (fx græsk slut-sigma "ΟΔΟΣ"/"οδοσ" eller tyrkisk
 * "İ"), og to linjer, Java ser som forskellige, ville ramme indekset som én og give 409.
 *
 * <p>Reglen: Unicode NFKC, mellemrum i enderne fjernes og samles til ét, og der foldes til små bogstaver via store
 * ({@code toUpperCase} og derefter {@code toLowerCase} med {@link Locale#ROOT}), så fx "ς" og "σ" og "ß" og "ss"
 * bliver ens.
 */
public final class TextKey {

    private TextKey() {
    }

    /** Null forbliver null. */
    public static String of(String text) {
        if (text == null) {
            return null;
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC).strip().replaceAll("\\s+", " ");
        return normalized.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    }
}
