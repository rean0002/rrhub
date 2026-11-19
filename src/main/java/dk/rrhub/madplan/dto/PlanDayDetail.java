package dk.rrhub.madplan.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code GET /api/weeks/{weekStart}/days/{dayOfWeek}} (trin 7e): én dag, der er hjemme, med dagens version af retten.
 * På en restedag er det kildedagens ret, personer og tilpasning ({@code leftoversFromDay}); en restedag har ingen egen.
 *
 * @param persons          dagens egne personer
 * @param recipe           retten (på en restedag kildedagens), eller null på en tom dag
 * @param leftoversFromDay kildedagen ved rester, ellers null
 * @param leftoverDays     de dage, der spiser rester af retten (på en restedag kildedagens restedage)
 * @param totalPersons     personerne, retten laves til (kildedagens plus restedagenes); mængderne i
 *                         {@code ingredients} er til så mange. Null på en tom dag
 * @param adjusted         retten er tilpasset (se {@link PlanDayResponse})
 * @param needsChoice      retten har en "vælg selv"-gruppe, hvor intet er valgt
 * @param ingredients      alle opskriftens linjer i rækkefølge med dagens markeringer, derefter de tilføjede
 * @param adjustments      de gemte ændringer i rækkefølge, med {@code stale} på dem, der ikke passer længere
 */
public record PlanDayDetail(int dayOfWeek, LocalDate date, int persons, PlanRecipeResponse recipe,
                            Integer leftoversFromDay, List<Integer> leftoverDays, Integer totalPersons,
                            boolean adjusted, boolean needsChoice, List<DayIngredientResponse> ingredients,
                            List<AdjustmentResponse> adjustments) {
}
