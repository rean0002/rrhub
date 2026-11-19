package dk.rrhub.madplan.model;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Én linje i dagens version af en ret (trin 7e): en linje fra opskriften med dagens valg, fjernelse og rettelse lagt
 * på, eller en tilføjet linje. Laves af DayIngredientsCalculator.
 *
 * <p>Mængden er til {@code basePersons} personer: rettens servings for en linje fra opskriften, og
 * {@code for_persons} for en rettet eller tilføjet linje. Til dagens personer er den
 * {@code amount × personer / basePersons} ({@link #scale}).
 *
 * @param ingredient  linjen i opskriften, eller null for en tilføjet linje
 * @param adjustment  rettelsen (CHANGE) eller den tilføjede linje (ADD), der giver mængden, ellers null
 * @param group       gruppen (null uden gruppe og for tilføjede linjer)
 * @param item        varen, eller null for en ukendt vare og en del-opskrift
 * @param componentRecipeId del-opskriften ("1 portion guacamole"), ellers null. Så er {@code amount} antal gange
 * @param choosable   linjen står i en "vælg selv"-gruppe
 * @param chosen      linjen er valgt i dag (kun i en "vælg selv"-gruppe)
 * @param removed     linjen er fjernet i dag
 */
public record DayIngredient(RecipeIngredient ingredient, RecipeAdjustment adjustment, String group, String name,
                            String rawText, Item item, BigDecimal amountMin, BigDecimal amount, Unit unit,
                            String unitLabel, String note, int basePersons, Integer componentRecipeId,
                            boolean choosable, boolean chosen, boolean removed) {

    /** En linje fra opskriften uden tilpasning, til rettens servings. */
    public static DayIngredient of(RecipeIngredient i, int servings) {
        return new DayIngredient(i, null, i.getGroupName(), i.getName(), i.getRawText(), i.getItem(),
                i.getAmountMin(), i.getAmount(), i.getUnit(), i.getUnitLabel(), i.getNote(), servings,
                i.getComponentRecipeId(), i.isChoosable(), false, false);
    }

    /** Linjen er tilføjet i dag (ADD). */
    public boolean added() {
        return ingredient == null;
    }

    /** Mængden er rettet i dag (CHANGE). */
    public boolean changed() {
        return ingredient != null && adjustment != null;
    }

    /** Tæller linjen med i dag (indkøbslisten og opskriften fra dagen)? Ikke fjernet, og valgt, hvis den skal vælges. */
    public boolean counts() {
        return !removed && (!choosable || chosen);
    }

    public boolean isComponent() {
        return componentRecipeId != null;
    }

    /** {@code value} (denne linjes mængde) til {@code persons} personer, rundet til 3 decimaler. Null forbliver null. */
    public BigDecimal scale(BigDecimal value, int persons) {
        return scale(value, persons, basePersons);
    }

    /** {@code value × persons / basePersons}, rundet til 3 decimaler. Null forbliver null. */
    public static BigDecimal scale(BigDecimal value, int persons, int basePersons) {
        if (value == null) {
            return null;
        }
        return value.multiply(BigDecimal.valueOf(persons))
                .divide(BigDecimal.valueOf(basePersons), MathContext.DECIMAL64)
                .setScale(3, RoundingMode.HALF_UP);
    }
}
