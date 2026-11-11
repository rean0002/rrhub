package dk.rrhub.madplan.service;

import dk.rrhub.core.model.Department;
import dk.rrhub.madplan.dto.Texts;
import dk.rrhub.madplan.model.CalculatedLine;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.ShoppingList;
import dk.rrhub.madplan.model.ShoppingListLine;
import dk.rrhub.madplan.model.TextKey;
import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Fletter ugens nye beregning ({@link ShoppingListCalculator}) ind i listens gemte linjer (trin 9, plan-v1 regel 1).
 * Ren logik uden database: {@link ShoppingListService} henter linjerne, kalder {@link #merge} og gemmer resultatet.
 *
 * <ul>
 *   <li><b>Nøgle:</b> varens id for kendte varer, ellers {@link TextKey#of} af navnet. Samme nøgle gemmes i
 *       {@code shopping_list_line.text_key}, som det unikke indeks står på, så Java og databasen altid er enige.</li>
 *   <li><b>Varen skal stadig bruges:</b> mængde, pakker, tekst, afdeling og retter opdateres, og status beholdes.
 *       Stiger behovet på en afkrydset linje, bliver den OPEN og "ændret" (se {@link ShoppingListLine#refresh}).</li>
 *   <li><b>Varen skal ikke længere bruges:</b> den genererede linje slettes, også hvis den var krydset af.</li>
 *   <li><b>Manuelle linjer</b> røres aldrig, heller ikke når samme vare også kommer fra planen.</li>
 *   <li><b>Kolonnernes længder:</b> tekst (150), mængdetekst (100) og retter (300) afkortes med "…". En mængde, der ikke
 *       passer i NUMERIC(10,3), gemmes ikke (teksten bærer den stadig).</li>
 * </ul>
 */
public final class ShoppingListMerger {

    static final int TEXT_MAX = 150;
    static final int AMOUNT_TEXT_MAX = 100;
    static final int RECIPE_NAMES_MAX = 300;
    /** NUMERIC(10,3): højst 7 cifre før kommaet. */
    private static final BigDecimal AMOUNT_LIMIT = new BigDecimal("10000000");
    private static final String MORE = ", …";

    private ShoppingListMerger() {
    }

    /**
     * Resultatet af en fletning.
     *
     * @param added   nye linjer, der skal gemmes
     * @param removed genererede linjer, der skal slettes
     * @param updated antal eksisterende linjer, der er ændret
     */
    public record Result(List<ShoppingListLine> added, List<ShoppingListLine> removed, int updated) {

        /** Er listen ændret, så revisionen skal tælles op? */
        public boolean changed() {
            return !added.isEmpty() || !removed.isEmpty() || updated > 0;
        }
    }

    /**
     * @param list        listen, nye linjer hører til
     * @param lines       listens linjer nu (manuelle springes over)
     * @param calculated  ugens nye beregning
     * @param items       vare ud fra id (i servicen en reference uden opslag)
     * @param departments afdeling ud fra id; null giver null
     */
    public static Result merge(ShoppingList list, List<ShoppingListLine> lines, List<CalculatedLine> calculated,
                               Function<Integer, Item> items, Function<Integer, Department> departments,
                               OffsetDateTime now) {
        Map<String, Wanted> wanted = wanted(calculated);
        List<ShoppingListLine> removed = new ArrayList<>();
        int updated = 0;
        for (ShoppingListLine line : lines) {
            if (!line.isGenerated()) {
                continue;
            }
            Wanted w = wanted.remove(key(line));
            if (w == null) {
                removed.add(line);
            } else if (apply(line, w, departments, now)) {
                updated++;
            }
        }
        List<ShoppingListLine> added = new ArrayList<>();
        for (Wanted w : wanted.values()) {
            Item item = w.itemId == null ? null : items.apply(w.itemId);
            ShoppingListLine line = ShoppingListLine.generated(list, item, w.text, department(departments, w), now);
            apply(line, w, departments, now);
            added.add(line);
        }
        return new Result(List.copyOf(added), List.copyOf(removed), updated);
    }

    private static boolean apply(ShoppingListLine line, Wanted w, Function<Integer, Department> departments,
                                 OffsetDateTime now) {
        return line.refresh(w.text, department(departments, w), w.neededAmount, w.neededUnit, w.packages,
                w.amountText, joinNames(List.copyOf(w.recipeNames), RECIPE_NAMES_MAX), now);
    }

    private static Department department(Function<Integer, Department> departments, Wanted w) {
        return w.departmentId == null ? null : departments.apply(w.departmentId);
    }

    /** De beregnede linjer pr. nøgle, tilpasset kolonnerne. */
    static Map<String, Wanted> wanted(List<CalculatedLine> calculated) {
        Map<String, Wanted> result = new LinkedHashMap<>();
        for (CalculatedLine c : calculated) {
            Wanted w = new Wanted(c);
            Wanted existing = result.get(w.key());
            if (existing == null) {
                result.put(w.key(), w);
            } else {
                // Kun muligt for to ukendte navne, der er ens efter afkortning til 150 tegn: læg dem sammen som tekst
                existing.combine(w);
            }
        }
        return result;
    }

    private static String key(ShoppingListLine line) {
        return line.getItem() != null ? itemKey(line.getItem().getId()) : textKey(line.getTextKey());
    }

    private static String itemKey(Integer itemId) {
        return "item:" + itemId;
    }

    /** {@code key} er allerede {@link TextKey#of}, som også gemmes i shopping_list_line.text_key. */
    private static String textKey(String key) {
        return "text:" + key;
    }

    /**
     * Retterne adskilt af ", ". Passer de ikke i {@code max} tegn, kommer så mange hele navne med, som der er plads
     * til, efterfulgt af ", …". Null, når der ingen retter er.
     */
    static String joinNames(List<String> names, int max) {
        if (names.isEmpty()) {
            return null;
        }
        String all = String.join(", ", names);
        if (all.length() <= max) {
            return all;
        }
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            String next = out.isEmpty() ? name : ", " + name;
            if (out.length() + next.length() + MORE.length() > max) {
                break;
            }
            out.append(next);
        }
        return out.isEmpty() ? Texts.shorten(all, max) : out + MORE;
    }

    /** Én beregnet linje, som den skal stå i shopping_list_line. */
    static final class Wanted {
        final Integer itemId;
        final String text;
        final Integer departmentId;
        BigDecimal neededAmount;
        Unit neededUnit;
        Integer packages;
        String amountText;
        final Set<String> recipeNames;

        private Wanted(CalculatedLine c) {
            itemId = c.itemId();
            text = itemId != null ? null : Texts.shorten(c.text(), TEXT_MAX);
            departmentId = c.departmentId();
            boolean fits = c.neededAmount() != null && c.neededAmount().abs().compareTo(AMOUNT_LIMIT) < 0;
            neededAmount = fits ? c.neededAmount() : null;
            neededUnit = fits ? c.neededUnit() : null;
            packages = c.packages();
            amountText = Texts.shorten(c.amountText(), AMOUNT_TEXT_MAX);
            recipeNames = new LinkedHashSet<>(c.recipeNames());
        }

        String key() {
            return itemId != null ? itemKey(itemId) : textKey(TextKey.of(text));
        }

        private void combine(Wanted other) {
            neededAmount = null;
            neededUnit = null;
            packages = null;
            if (amountText == null) {
                amountText = other.amountText;
            } else if (other.amountText != null) {
                amountText = Texts.shorten(amountText + " + " + other.amountText, AMOUNT_TEXT_MAX);
            }
            recipeNames.addAll(other.recipeNames);
        }
    }
}
