package dk.rrhub.madplan.parse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Regel 10 i docs/plan-v1.md: °F omregnes til °C og rundes til nærmeste 5. Andre tal røres ikke. */
class FahrenheitConverterTest {

    @Test
    void planensEksempel() {
        assertEquals("Bag ved 175 °C i 1,5 time", FahrenheitConverter.toCelsius("Bag ved 350°F i 1,5 time"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "350°F", "350 °F", "350° F", "350°f", "350ºF", "350˚F", "350°Fahrenheit", "350 F", "350F",
            "350 fahrenheit", "350 Fahrenheit", "350 grader F", "350 Grader F", "350 grader f", "350 grader Fahrenheit",
            "350 degrees F", "350 degree F", "350 deg F", "350 deg. F", "350 degrees Fahrenheit"})
    void alleFormerGiver175(String temperature) {
        assertEquals("Bag ved 175 °C nu.", FahrenheitConverter.toCelsius("Bag ved " + temperature + " nu."));
    }

    @ParameterizedTest
    @CsvSource({
            "0°F, -20 °C",       // -17,8
            "32°F, 0 °C",
            "212°F, 100 °C",
            "325°F, 165 °C",     // 162,8
            "375°F, 190 °C",     // 190,6
            "400°F, 205 °C",     // 204,4
            "425°F, 220 °C",     // 218,3
            "450°F, 230 °C",     // 232,2
            "500°F, 260 °C",
            "999°F, 535 °C",
            "-4°F, -20 °C",
            "-40°F, -40 °C",
            "350.5°F, 175 °C",
            "'350-375°F', '175-190 °C'",
            "'350 – 375 °F', '175-190 °C'",
            "150 F, 65 °C",
            "550 F, 290 °C"})
    void omregningOgAfrunding(String input, String expected) {
        assertEquals(expected, FahrenheitConverter.toCelsius(input));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "180 grader", "180°C", "180 °C", "180 grader C", "Bag ved 180 grader i 20 min.",
            "2 F-16", "Et F-vitamin", "kl. 18", "Klokken 18 F", "149 F", "551 F", "350 f", "350 Fx", "350 Fløde",
            "1000°F", "1.350°F", "B350F", "Rum 12F", "F", "°F", "1,5 time", "3-4 andelår", "Gas 4", "100 g mel"})
    void andreTalRøresIkke(String text) {
        assertEquals(text, FahrenheitConverter.toCelsius(text));
    }

    @ParameterizedTest
    @CsvSource({
            "'Bag ved 350°F (180°C) i en time.', 'Bag ved 180°C i en time.'",
            "'Bag ved 350 °F ( 175 °C ) i en time.', 'Bag ved 175 °C i en time.'",
            "'Bag ved 350°F/180°C i en time.', 'Bag ved 180°C i en time.'",
            "'Bag ved 180°C (350°F) i en time.', 'Bag ved 180°C i en time.'",
            "'Bag ved 180 grader (350 F) i en time.', 'Bag ved 180 grader i en time.'",
            "'Bag ved 180°C / 350°F i en time.', 'Bag ved 180°C i en time.'"})
    void celsiusVedSidenAfBeholdes(String input, String expected) {
        assertEquals(expected, FahrenheitConverter.toCelsius(input));
    }

    @Test
    void flereTemperaturerIÉnTekst() {
        assertEquals("Start ved 230 °C, og skru ned til 175 °C efter 10 min.",
                FahrenheitConverter.toCelsius("Start ved 450°F, og skru ned til 350°F efter 10 min."));
    }

    @Test
    void nullOgTomt() {
        assertNull(FahrenheitConverter.toCelsius(null));
        assertEquals("", FahrenheitConverter.toCelsius(""));
    }
}
