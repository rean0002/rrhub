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

/**
 * Tolker ingredienser mod det indloggede medlems varekatalog. Kataloget (navne og aliasser) hentes én gang
 * pr. kald, og kun for husstanden. Bruges af {@code POST /api/recipes/parse}.
 *
 * <p><b>Del-opskrifter (trin 6h):</b> en linje med "portion"/"portioner" efter en mængde uden interval ("1 portion
 * guacamole", "½ portion peanutsauce"), hvis navn (uden note) er en af husstandens opskrifter, bliver en del-opskrift
 * med {@code componentRecipeId}. Navnene sammenlignes med {@link TextKey} (uden hensyn til store og små bogstaver og
 * mellemrum). Opskriften vinder over en vare med samme navn. Uden match er det en almindelig ukendt ingrediens.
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
            Object[] recipe = mayBeComponent(ingredient) ? byName.get(TextKey.of(ingredient.name())) : null;
            result.add(recipe == null ? ingredient : ingredient.asComponent((Integer) recipe[0], (String) recipe[1]));
        }
        return result;
    }

    /** "portion" efter en mængde uden interval og med et navn. */
    static boolean mayBeComponent(ParsedIngredient ingredient) {
        return IngredientParser.PORTION.equals(ingredient.unitLabel()) && ingredient.unit() == null
                && ingredient.amount() != null && ingredient.amountMin() == null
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
