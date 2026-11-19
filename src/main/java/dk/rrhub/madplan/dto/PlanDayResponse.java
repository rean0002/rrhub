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
 * @param adjusted         kun på dage med en ret (trin 7e): dagen har en tilpasning (fyld, fjernet, rettet eller
 *                         tilføjet, også en, der ikke passer længere). Ellers false, også på restedage
 * @param needsChoice      kun på dage med en ret (trin 7e): retten har en "vælg selv"-gruppe, hvor intet er valgt.
 *                         Ellers false, også på restedage
 */
public record PlanDayResponse(int dayOfWeek, LocalDate date, boolean home, Integer persons, PlanRecipeResponse recipe,
                              Integer leftoversFromDay, List<Integer> leftoverDays, Integer totalPersons,
                              boolean adjusted, boolean needsChoice) {

    /** Uden tilpasning (trin 7e). */
    public PlanDayResponse(int dayOfWeek, LocalDate date, boolean home, Integer persons, PlanRecipeResponse recipe,
                           Integer leftoversFromDay, List<Integer> leftoverDays, Integer totalPersons) {
        this(dayOfWeek, date, home, persons, recipe, leftoversFromDay, leftoverDays, totalPersons, false, false);
    }

    public static PlanDayResponse away(int dayOfWeek, LocalDate date) {
        return new PlanDayResponse(dayOfWeek, date, false, null, null, null, List.of(), null);
    }
}
