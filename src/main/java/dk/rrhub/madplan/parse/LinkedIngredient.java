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
        String matchedAlias) {

    /** Uden alias (varens eget navn eller en ukendt vare). */
    public LinkedIngredient(String rawText, String splitFrom, String group, BigDecimal amountMin, BigDecimal amount,
                            Unit unit, String unitLabel, String name, String note, String convertedFrom,
                            Integer itemId, String itemName, boolean isStaple, Integer stepIndex) {
        this(rawText, splitFrom, group, amountMin, amount, unit, unitLabel, name, note, convertedFrom, itemId,
                itemName, isStaple, stepIndex, null, null);
    }

    public static LinkedIngredient of(ParsedIngredient p, Integer stepIndex) {
        return new LinkedIngredient(p.rawText(), p.splitFrom(), p.group(), p.amountMin(), p.amount(), p.unit(),
                p.unitLabel(), p.name(), p.note(), p.convertedFrom(), p.itemId(), p.itemName(), p.isStaple(),
                stepIndex, p.matchedAliasId(), p.matchedAlias());
    }
}
