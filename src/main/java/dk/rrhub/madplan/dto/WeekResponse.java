package dk.rrhub.madplan.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * Svaret fra {@code GET}, {@code PUT} og {@code DELETE} under {@code /api/weeks/{weekStart}}: hele ugen, fordi en
 * ændring af én dag kan tømme restedage senere i ugen.
 *
 * @param defaultPersons husstandens standardantal; Tavlen viser kun personer, når en dag afviger
 * @param days           altid 7 dage, mandag til søndag
 */
public record WeekResponse(LocalDate weekStart, int defaultPersons, List<PlanDayResponse> days) {
}
