package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;
import java.util.List;

import static dk.rrhub.madplan.dto.Decimals.plain;

/**
 * En ingrediens i {@code GET /api/recipes/{id}}. Mængder er uden overflødige nuller (400, ikke 400.000).
 *
 * @param itemName  katalognavnet, eller null for en ukendt vare
 * @param stepIndexes de trin, ingrediensen bruges i, som index i opskriftens {@code steps}, stigende. Tom, når den
 *                    ikke er koblet til et trin. Mængden vises kun ved det første
 * @param componentRecipeId   del-opskriften ("1 portion guacamole"), eller null. Dens ingredienser og trin står i
 *                            {@link RecipeDetail#components()}
 * @param componentRecipeName del-opskriftens navn, eller null
 * @param choosable linjen hører til en "vælg selv"-gruppe ("Fyld (vælg):", trin 7d); ens for hele gruppen
 */
public record RecipeIngredientResponse(Integer id, int position, String group, String rawText, String name,
                                       Integer itemId, String itemName, @JsonProperty("isStaple") boolean isStaple,
                                       BigDecimal amountMin, BigDecimal amount, Unit unit, String unitLabel,
                                       String note, List<Integer> stepIndexes, Integer componentRecipeId,
                                       String componentRecipeName, boolean choosable) {

    public static RecipeIngredientResponse of(RecipeIngredient i, List<Integer> stepIndexes) {
        Item item = i.getItem();
        return new RecipeIngredientResponse(i.getId(), i.getPosition(), i.getGroupName(), i.getRawText(),
                i.getName(), item == null ? null : item.getId(), item == null ? null : item.getName(),
                item != null && item.isStaple(), plain(i.getAmountMin()), plain(i.getAmount()), i.getUnit(),
                i.getUnitLabel(), i.getNote(), stepIndexes, i.getComponentRecipeId(),
                i.isComponent() ? i.getComponentRecipe().getName() : null, i.isChoosable());
    }
}
