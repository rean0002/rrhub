package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;
import java.util.List;

/**
 * En ingrediens i forhåndsvisningen af en opskrift: felterne fra {@link ParsedIngredient} og de trin, den
 * automatisk er koblet til (regel 11). Flad, så JSON'en svarer til {@code POST /api/recipes/parse} i
 * docs/plan-v1.md.
 *
 * @param stepIndexes index i {@link RecipeParseResult#steps()} på de trin, der nævner ingrediensen, stigende; tom,
 *                    når intet trin nævner den
 * @param matchedAliasId aliasset, varen blev fundet via, eller null (se {@link ParsedIngredient})
 * @param matchedAlias   aliassets tekst, eller null
 * @param componentRecipeId   del-opskriften ("1 portion guacamole"), eller null (se {@link ParsedIngredient})
 * @param componentRecipeName del-opskriftens navn, eller null
 * @param choosable linjen står i en "vælg selv"-gruppe ("Fyld (vælg):"), se {@link ParsedIngredient}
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
        List<Integer> stepIndexes,
        Integer matchedAliasId,
        String matchedAlias,
        Integer componentRecipeId,
        String componentRecipeName,
        boolean choosable) {

    public LinkedIngredient {
        stepIndexes = stepIndexes == null ? List.of() : List.copyOf(stepIndexes);
    }

    /** Uden alias (varens eget navn eller en ukendt vare). */
    public LinkedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, List<Integer> stepIndexes) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, stepIndexes, null, null, null, null, false);
    }

    /** Ikke en del-opskrift. */
    public LinkedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, List<Integer> stepIndexes,
                            Integer matchedAliasId, String matchedAlias) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, stepIndexes, matchedAliasId, matchedAlias, null, null, false);
    }

    public static LinkedIngredient of(ParsedIngredient p, List<Integer> stepIndexes) {
        return new LinkedIngredient(p.rawText(), p.splitFrom(), p.group(), p.amountMin(), p.amount(), p.unit(),
                p.unitLabel(), p.name(), p.note(), p.convertedFrom(), p.itemId(), p.itemName(), p.isStaple(),
                stepIndexes, p.matchedAliasId(), p.matchedAlias(), p.componentRecipeId(), p.componentRecipeName(),
                p.choosable());
    }
}
