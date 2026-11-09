package dk.rrhub.madplan.dto;

import dk.rrhub.core.exception.InvalidInputException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WeekPathTest {

    @Test
    void mandageGodkendes() {
        LocalDate monday = LocalDate.of(2026, 11, 9);
        assertEquals(monday, WeekPath.weekStart(monday));
        assertEquals(LocalDate.of(2000, 1, 3), WeekPath.weekStart(LocalDate.of(2000, 1, 3)));
        assertEquals(LocalDate.of(2099, 12, 28), WeekPath.weekStart(LocalDate.of(2099, 12, 28)));
    }

    @Test
    void andreUgedageAfvises() {
        for (int d = 1; d <= 6; d++) {
            LocalDate day = LocalDate.of(2026, 11, 9).plusDays(d);
            InvalidInputException e = assertThrows(InvalidInputException.class, () -> WeekPath.weekStart(day));
            assertEquals("weekStart", e.field());
            assertEquals("Ugen skal starte på en mandag.", e.getMessage());
        }
        assertThrows(InvalidInputException.class, () -> WeekPath.weekStart(null));
    }

    @Test
    void mandageUdenForÅr2000Til2099Afvises() {
        assertEquals("Vælg en uge mellem år 2000 og 2099.",
                assertThrows(InvalidInputException.class, () -> WeekPath.weekStart(LocalDate.of(1999, 12, 27)))
                        .getMessage());
        assertThrows(InvalidInputException.class, () -> WeekPath.weekStart(LocalDate.of(2100, 1, 4)));
    }

    @Test
    void ugedagSkalVære1Til7() {
        assertEquals(1, WeekPath.dayOfWeek(1));
        assertEquals(7, WeekPath.dayOfWeek(7));
        assertEquals("dayOfWeek", assertThrows(InvalidInputException.class, () -> WeekPath.dayOfWeek(0)).field());
        assertThrows(InvalidInputException.class, () -> WeekPath.dayOfWeek(8));
        assertThrows(InvalidInputException.class, () -> WeekPath.dayOfWeek(-1));
    }
}
