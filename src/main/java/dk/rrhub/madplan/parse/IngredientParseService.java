package dk.rrhub.madplan.parse;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.ItemAlias;
import dk.rrhub.madplan.model.TextKey;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tolker ingredienser mod det indloggede medlems varekatalog. Kataloget (navne og aliasser) hentes én gang
 * pr. kald, og kun for husstanden. Bruges af {@code POST /api/recipes/parse}.
 *
 * <p><b>Del-opskrifter (trin 6h):</b> en linje med "portion"/"portioner" efter en mængde ("1 portion guacamole",
 * "½ portion peanutsauce"), hvis tekst er en af husstandens opskrifter, bliver en del-opskrift med
 * {@code componentRecipeId}. Først prøves hele resten af linjen efter "portion" ("Rødløg, syltede", "Salsa (mild)"),
 * så et navn med komma eller parentes også findes, og derefter navnet uden note ("guacamole (hjemmelavet)").
 * Navnene sammenlignes med {@link TextKey} (uden hensyn til store og små bogstaver og mellemrum). Opskriften vinder
 * over en vare med samme navn. Et interval ("1-2 portioner guacamole") findes også, så gem kan sige "kan ikke have et
 * interval" ved linjen i stedet for at koble den til en vare. Uden match er det en almindelig ukendt ingrediens.
 * Opskrifternes navne hentes kun, når en linje har "portion".
 */
@Service
public class IngredientParseService {

    private final ItemRepository items;
    private final RecipeRepository recipes;
    private final CurrentHousehold currentHousehold;

    public IngredientParseService(ItemRepository items, RecipeRepository recipes, CurrentHousehold currentHousehold) {
        this.items = items;
        this.recipes = recipes;
        this.currentHousehold = currentHousehold;
    }

    /**
     * Ingredienserne og katalogets navne pr. vare fra samme opslag.
     *
     * @param ingredients   de tolkede ingredienser
     * @param namesByItemId navne og aliasser pr. vare, til trinkoblingen (regel 11)
     */
    public record WithCatalog(List<ParsedIngredient> ingredients, Map<Integer, List<String>> namesByItemId) {
    }

    /** @throws InvalidInputException (400) hvis teksten er for lang */
    @Transactional(readOnly = true)
    public List<ParsedIngredient> parse(String ingredientsText) {
        return parseWithCatalog(ingredientsText).ingredients();
    }

    /** Som {@link #parse}, men giver også katalogets navne, så kataloget kun hentes én gang. */
    @Transactional(readOnly = true)
    public WithCatalog parseWithCatalog(String ingredientsText) {
        try {
            IngredientParser.checkSize(ingredientsText);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("ingredientsText", e.getMessage());
        }
        CatalogItemMatcher matcher = matcherForCurrentHousehold();
        List<ParsedIngredient> parsed = new IngredientParser(matcher).parse(ingredientsText);
        return new WithCatalog(linkComponents(parsed), matcher.namesByItemId());
    }

    /**
     * Hver tekst tolket for sig med ét opslag i kataloget (trin 7e: tilføjede linjer på en dag).
     *
     * @throws InvalidInputException (400) hvis en tekst er for lang
     */
    @Transactional(readOnly = true)
    public List<List<ParsedIngredient>> parseEach(List<String> texts) {
        CatalogItemMatcher matcher = matcherForCurrentHousehold();
        IngredientParser parser = new IngredientParser(matcher);
        List<List<ParsedIngredient>> result = new ArrayList<>(texts.size());
        for (String text : texts) {
            try {
                IngredientParser.checkSize(text);
            } catch (IllegalArgumentException e) {
                throw new InvalidInputException("ingredientsText", e.getMessage());
            }
            result.add(linkComponents(parser.parse(text)));
        }
        return result;
    }

    /** Linjer som "1 portion guacamole", hvis navn er en af husstandens opskrifter, bliver del-opskrifter. */
    private List<ParsedIngredient> linkComponents(List<ParsedIngredient> parsed) {
        if (parsed.stream().noneMatch(IngredientParseService::mayBeComponent)) {
            return parsed;
        }
        // Ved to opskrifter med samme navn vinder den ældste (laveste id)
        Map<String, Object[]> byName = new HashMap<>();
        for (Object[] row : recipes.findIdsAndNames(currentHousehold.householdId())) {
            byName.putIfAbsent(TextKey.of((String) row[1]), row);
        }
        List<ParsedIngredient> result = new ArrayList<>(parsed.size());
        for (ParsedIngredient ingredient : parsed) {
            result.add(mayBeComponent(ingredient) ? asComponent(ingredient, byName) : ingredient);
        }
        return result;
    }

    /**
     * Linjen som del-opskrift, hvis hele resten efter "portion" eller navnet uden note er en opskrift, ellers uændret.
     * Ved hele resten bliver den navnet, og noten fjernes ("1 portion Rødløg, syltede" er ikke rødløg med en note).
     */
    private static ParsedIngredient asComponent(ParsedIngredient ingredient, Map<String, Object[]> byName) {
        String rest = textAfterPortion(ingredient.rawText());
        // Er resten bare navnet, beholdes parserens note (fx "evt." foran mængden)
        boolean longer = rest != null && !TextKey.of(rest).equals(TextKey.of(ingredient.name()));
        Object[] recipe = longer ? byName.get(TextKey.of(rest)) : null;
        if (recipe != null) {
            return ingredient.asComponent((Integer) recipe[0], (String) recipe[1], rest, null);
        }
        recipe = byName.get(TextKey.of(ingredient.name()));
        return recipe == null ? ingredient : ingredient.asComponent((Integer) recipe[0], (String) recipe[1]);
    }

    /** "1 portion" eller "1-2 portioner" efterfulgt af mellemrum: det første ord "portion"/"portioner" i linjen. */
    private static final Pattern AFTER_PORTION =
            Pattern.compile("^.*?(?<!\\p{L})portion(?:er)?\\s+(.+)$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Hele teksten efter "portion"/"portioner" ("Rødløg, syltede"), trimmet, eller null. */
    static String textAfterPortion(String rawText) {
        if (rawText == null) {
            return null;
        }
        Matcher m = AFTER_PORTION.matcher(rawText.strip());
        if (!m.matches()) {
            return null;
        }
        String rest = m.group(1).strip();
        return rest.isEmpty() ? null : rest;
    }

    /** "portion" efter en mængde (også et interval, som afvises ved gem) og med et navn. */
    static boolean mayBeComponent(ParsedIngredient ingredient) {
        return IngredientParser.PORTION.equals(ingredient.unitLabel()) && ingredient.unit() == null
                && ingredient.amount() != null
                && ingredient.name() != null && !ingredient.name().isBlank();
    }

    /**
     * Katalogets navne og aliasser pr. vare fra ét opslag, præcis som {@link #parseWithCatalog} giver dem til
     * trinkoblingen. Bruges til de fede ord ({@code steps[].mentions}) ved {@code GET /api/recipes/{id}}, så de
     * følger samme regel som koblingen.
     */
    @Transactional(readOnly = true)
    public Map<Integer, List<String>> catalogNames() {
        return matcherForCurrentHousehold().namesByItemId();
    }

    /** Varenavne først og aliasser bagefter, så et navn vinder, hvis gamle data skulle have samme ord to steder. */
    CatalogItemMatcher matcherForCurrentHousehold() {
        List<Item> catalog = items.findAllWithAliases(currentHousehold.householdId());
        List<CatalogItemMatcher.Entry> entries = new ArrayList<>();
        for (Item item : catalog) {
            entries.add(new CatalogItemMatcher.Entry(item.getName(), item.getId(), item.getName(), item.isStaple()));
        }
        for (Item item : catalog) {
            for (ItemAlias alias : item.getAliases()) {
                entries.add(new CatalogItemMatcher.Entry(alias.getAlias(), item.getId(), item.getName(),
                        item.isStaple(), alias.getId()));
            }
        }
        return new CatalogItemMatcher(entries);
    }
}
