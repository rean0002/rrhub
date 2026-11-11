package dk.rrhub.madplan.parse;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.ItemAlias;
import dk.rrhub.madplan.repository.ItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tolker ingredienser mod det indloggede medlems varekatalog. Kataloget (navne og aliasser) hentes én gang
 * pr. kald, og kun for husstanden. Bruges af {@code POST /api/recipes/parse}.
 */
@Service
public class IngredientParseService {

    private final ItemRepository items;
    private final CurrentHousehold currentHousehold;

    public IngredientParseService(ItemRepository items, CurrentHousehold currentHousehold) {
        this.items = items;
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
        return new WithCatalog(new IngredientParser(matcher).parse(ingredientsText), matcher.namesByItemId());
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
