package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import dk.rrhub.madplan.model.DayIngredient;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;

import static dk.rrhub.madplan.dto.Decimals.plain;

/**
 * En linje i dagens version af retten i {@code GET /api/weeks/{weekStart}/days/{dayOfWeek}} (trin 7e). Alle mængder
 * er til dagens personer inkl. rester ({@code totalPersons}), rundet til 3 decimaler og uden overflødige nuller.
 *
 * @param ingredientId   linjen i opskriften (sendes med i CHOOSE, REMOVE og CHANGE), eller null for en tilføjet linje
 * @param counts         linjen tæller i dag (på indkøbslisten og i opskriften fra dagen): ikke fjernet, og valgt, hvis
 *                       den står i en "vælg selv"-gruppe
 * @param chosen         valgt i dag (kun i en "vælg selv"-gruppe)
 * @param removed        fjernet i dag
 * @param changed        mængden er rettet i dag; {@code originalAmount}/{@code originalAmountMin} er så opskriftens
 * @param added          tilføjet i dag; så er {@code group} null
 * @param originalAmountMin opskriftens laveste tal i et interval til dagens personer, når mængden er rettet, ellers null
 * @param originalAmount    opskriftens mængde til dagens personer, når mængden er rettet, ellers null
 */
public record DayIngredientResponse(Integer ingredientId, String group, String rawText, String name, Integer itemId,
                                    String itemName, @JsonProperty("isStaple") boolean isStaple, BigDecimal amountMin,
                                    BigDecimal amount, Unit unit, String unitLabel, String note,
                                    Integer componentRecipeId, boolean choosable, boolean counts, boolean chosen,
                                    boolean removed, boolean changed, boolean added, BigDecimal originalAmountMin,
                                    BigDecimal originalAmount) {

    /** @param persons dagens personer inkl. rester */
    public static DayIngredientResponse of(DayIngredient line, int persons) {
        Item item = line.item();
        RecipeIngredient source = line.ingredient();
        boolean changed = line.changed();
        int servings = source == null ? 1 : source.getRecipe().getServings();
        return new DayIngredientResponse(source == null ? null : source.getId(), line.group(), line.rawText(),
                line.name(), item == null ? null : item.getId(), item == null ? null : item.getName(),
                item != null && item.isStaple(), plain(line.scale(line.amountMin(), persons)),
                plain(line.scale(line.amount(), persons)), line.unit(), line.unitLabel(), line.note(),
                line.componentRecipeId(), line.choosable(), line.counts(), line.chosen(), line.removed(), changed,
                line.added(),
                changed ? plain(DayIngredient.scale(source.getAmountMin(), persons, servings)) : null,
                changed ? plain(DayIngredient.scale(source.getAmount(), persons, servings)) : null);
    }
}
