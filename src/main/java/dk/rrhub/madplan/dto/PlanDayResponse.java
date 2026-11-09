package dk.rrhub.madplan.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * En dag i {@code GET /api/weeks/{weekStart}}. Der er altid 7 dage, mandag til søndag.
 *
 * @param dayOfWeek        1 = mandag ... 7 = søndag
 * @param date             dagens dato
 * @param home             true, hvis dagen er planlagt hjemme; false er ude (eller ikke planlagt, det er det samme i v1)
 * @param persons          personer på dagen, null når man er ude
 * @param recipe           dagens egen ret, null ved rester, en tom dag eller ude
 * @param leftoversFromDay kildedagen ved rester, ellers null
 * @param leftoverDays     de senere dage, der spiser rester af dagens ret (tom liste, hvis ingen)
 * @param totalPersons     kun på dage med en ret: egne personer plus personerne på restedagene. Retten skaleres til
 *                         det antal (og det gør indkøbslisten også). Null på andre dage
 */
public record PlanDayResponse(int dayOfWeek, LocalDate date, boolean home, Integer persons, PlanRecipeResponse recipe,
                              Integer leftoversFromDay, List<Integer> leftoverDays, Integer totalPersons) {

    public static PlanDayResponse away(int dayOfWeek, LocalDate date) {
        return new PlanDayResponse(dayOfWeek, date, false, null, null, null, List.of(), null);
    }
}
