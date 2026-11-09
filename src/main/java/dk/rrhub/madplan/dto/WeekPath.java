package dk.rrhub.madplan.dto;

import dk.rrhub.core.exception.InvalidInputException;

import java.time.DayOfWeek;
import java.time.LocalDate;

/**
 * Tjek af ugen og ugedagen i adressen {@code /api/weeks/{weekStart}/days/{dayOfWeek}}, før noget slås op. Bruges af
 * controlleren og igen af WeekPlanService.
 */
public final class WeekPath {

    /** Uger uden for dette interval er en tastefejl i adressen og afvises, så de aldrig bliver til rækker. */
    static final int FIRST_YEAR = 2000;
    static final int LAST_YEAR = 2099;

    private WeekPath() {
    }

    /** @throws InvalidInputException (400) hvis datoen ikke er en mandag mellem år 2000 og 2099 */
    public static LocalDate weekStart(LocalDate weekStart) {
        if (weekStart == null || weekStart.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new InvalidInputException("weekStart", "Ugen skal starte på en mandag.");
        }
        if (weekStart.getYear() < FIRST_YEAR || weekStart.getYear() > LAST_YEAR) {
            throw new InvalidInputException("weekStart", "Vælg en uge mellem år 2000 og 2099.");
        }
        return weekStart;
    }

    /** @throws InvalidInputException (400) hvis dagen ikke er 1-7 */
    public static int dayOfWeek(int dayOfWeek) {
        if (dayOfWeek < 1 || dayOfWeek > 7) {
            throw new InvalidInputException("dayOfWeek", "Vælg en dag fra mandag (1) til søndag (7).");
        }
        return dayOfWeek;
    }
}
