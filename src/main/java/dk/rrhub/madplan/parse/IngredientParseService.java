package dk.rrhub.madplan.parse;

import dk.rrhub.core.CurrentHousehold;
import dk.rrhub.core.web.InvalidInputException;
import dk.rrhub.madplan.Item;
import dk.rrhub.madplan.ItemAlias;
import dk.rrhub.madplan.ItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * Tolker ingredienser mod det indloggede medlems varekatalog. Kataloget (navne og aliasser) hentes én gang
 * pr. kald, og kun for husstanden. Bruges af {@code POST /api/recipes/parse}, når det kommer (trin 5/6b).
 */
@Service
public class IngredientParseService {

    private final ItemRepository items;
    private final CurrentHousehold currentHousehold;

    public IngredientParseService(ItemRepository items, CurrentHousehold currentHousehold) {
        this.items = items;
        this.currentHousehold = currentHousehold;
    }

    /** @throws InvalidInputException (400) hvis teksten er for lang */
    @Transactional(readOnly = true)
    public List<ParsedIngredient> parse(String ingredientsText) {
        try {
            IngredientParser.checkSize(ingredientsText);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("ingredientsText", e.getMessage());
        }
        return new IngredientParser(matcherForCurrentHousehold()).parse(ingredientsText);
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
                        item.isStaple()));
            }
        }
        return new CatalogItemMatcher(entries);
    }
}
