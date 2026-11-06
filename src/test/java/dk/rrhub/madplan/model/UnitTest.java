package dk.rrhub.madplan.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Omregning mellem enheder: kun inden for samme dimension, og altid med BigDecimal. */
class UnitTest {

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "forventede " + expected + ", fik " + actual);
    }

    @Test
    void gramOgKilo() {
        assertAmount("1.5", Unit.G.convert(new BigDecimal("1500"), Unit.KG));
        assertAmount("250", Unit.KG.convert(new BigDecimal("0.25"), Unit.G));
    }

    @Test
    void volumen() {
        assertAmount("0.2", Unit.DL.convert(new BigDecimal("2"), Unit.L));
        assertAmount("250", Unit.DL.convert(new BigDecimal("2.5"), Unit.ML));
        assertAmount("1500", Unit.L.convert(new BigDecimal("1.5"), Unit.ML));
        assertAmount("45", Unit.SPSK.convert(new BigDecimal("3"), Unit.ML));
        assertAmount("10", Unit.TSK.convert(new BigDecimal("2"), Unit.ML));
        assertAmount("1", Unit.TSK.convert(new BigDecimal("3"), Unit.SPSK));
        assertAmount("0.15", Unit.SPSK.convert(new BigDecimal("1"), Unit.DL));
    }

    @Test
    void tredjedeleGiverIkkeFejl() {
        BigDecimal third = Unit.TSK.convert(BigDecimal.ONE, Unit.SPSK);
        assertTrue(third.compareTo(new BigDecimal("0.3333")) > 0 && third.compareTo(new BigDecimal("0.3334")) < 0);
    }

    @Test
    void sammeEnhedGiverSammeMængde() {
        assertAmount("3", Unit.STK.convert(new BigDecimal("3"), Unit.STK));
        assertAmount("2", Unit.PK.convert(new BigDecimal("2"), Unit.PK));
    }

    @Test
    void forskelligeDimensionerKanIkkeOmregnes() {
        assertFalse(Unit.G.canConvert(Unit.ML));
        assertFalse(Unit.SPSK.canConvert(Unit.G));
        assertFalse(Unit.STK.canConvert(Unit.PK));
        assertFalse(Unit.KG.canConvert(null));
        assertThrows(IllegalArgumentException.class, () -> Unit.G.convert(BigDecimal.ONE, Unit.ML));
        assertThrows(IllegalArgumentException.class, () -> Unit.STK.convert(BigDecimal.ONE, Unit.PK));
    }

    @Test
    void dimensionerOgFaktorer() {
        assertEquals(Unit.Dimension.MASS, Unit.KG.dimension());
        assertEquals(Unit.Dimension.VOLUME, Unit.SPSK.dimension());
        assertEquals(Unit.Dimension.COUNT, Unit.STK.dimension());
        assertEquals(Unit.Dimension.PACKAGE, Unit.PK.dimension());
        assertAmount("15", Unit.SPSK.factor());
        assertTrue(Unit.ML.canConvert(Unit.L));
    }
}
