package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;

/**
 * En ingrediens i forhåndsvisningen af en opskrift: felterne fra {@link ParsedIngredient} og det trin, den
 * automatisk er koblet til (regel 11). Flad, så JSON'en svarer til {@code POST /api/recipes/parse} i
 * docs/plan-v1.md.
 *
 * @param stepIndex index i {@link RecipeParseResult#steps()}, eller null når intet trin nævner ingrediensen
 * @param matchedAliasId aliasset, varen blev fundet via, eller null (se {@link ParsedIngredient})
 * @param matchedAlias   aliassets tekst, eller null
 * @param componentRecipeId   del-opskriften ("1 portion guacamole"), eller null (se {@link ParsedIngredient})
 * @param componentRecipeName del-opskriftens navn, eller null
 */
public record LinkedIngredient(
        String rawText,
        String splitFrom,
        String group,
        BigDecimal amountMin,
        BigDecimal amount,
        Unit unit,
        String unitLabel,
        String name,
        String note,
        String convertedFrom,
        Integer itemId,
        String itemName,
        boolean isStaple,
        Integer stepIndex,
        Integer matchedAliasId,
        String matchedAlias,
        Integer componentRecipeId,
        String componentRecipeName) {

    /** Uden alias (varens eget navn eller en ukendt vare). */
    public LinkedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, Integer stepIndex) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, stepIndex, null, null, null, null);
    }

    /** Ikke en del-opskrift. */
    public LinkedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, Integer stepIndex,
                            Integer matchedAliasId, String matchedAlias) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, stepIndex, matchedAliasId, matchedAlias, null, null);
    }

    public static LinkedIngredient of(ParsedIngredient p, Integer stepIndex) {
        return new LinkedIngredient(p.rawText(), p.splitFrom(), p.group(), p.amountMin(), p.amount(), p.unit(),
                p.unitLabel(), p.name(), p.note(), p.convertedFrom(), p.itemId(), p.itemName(), p.isStaple(),
                stepIndex, p.matchedAliasId(), p.matchedAlias(), p.componentRecipeId(), p.componentRecipeName());
    }
}
