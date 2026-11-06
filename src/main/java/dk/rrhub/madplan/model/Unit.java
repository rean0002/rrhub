package dk.rrhub.madplan.model;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Enhederne for varer og ingredienser. Samme værdier som CHECK-reglen på item.unit i schema.sql.
 *
 * Hver enhed hører til en dimension og har en faktor til dimensionens basisenhed (g, ml, stk, pakke).
 * Der kan kun omregnes inden for samme dimension: 1 spsk kan blive til ml, men aldrig til gram.
 * Ord som "fed" og "skiver" er ikke enheder (de gemmes som unit_label, se docs/plan-v1.md).
 */
public enum Unit {
    G(Dimension.MASS, "1"),
    KG(Dimension.MASS, "1000"),
    ML(Dimension.VOLUME, "1"),
    DL(Dimension.VOLUME, "100"),
    L(Dimension.VOLUME, "1000"),
    SPSK(Dimension.VOLUME, "15"),
    TSK(Dimension.VOLUME, "5"),
    STK(Dimension.COUNT, "1"),
    /** Dåse, pose, bundt: tæller direkte som hele pakker. */
    PK(Dimension.PACKAGE, "1");

    public enum Dimension { MASS, VOLUME, COUNT, PACKAGE }

    private final Dimension dimension;
    private final BigDecimal factor;

    Unit(Dimension dimension, String factor) {
        this.dimension = dimension;
        this.factor = new BigDecimal(factor);
    }

    public Dimension dimension() {
        return dimension;
    }

    /** Hvor mange basisenheder (g, ml, stk, pakke) én af denne enhed er. */
    public BigDecimal factor() {
        return factor;
    }

    public boolean canConvert(Unit to) {
        return to != null && dimension == to.dimension;
    }

    /**
     * Omregner en mængde til en anden enhed i samme dimension, fx 2 dl til 0,2 l.
     * Divisionen bruger 16 betydende cifre, så 1 tsk giver 0,3333… spsk. Afrunding sker først ved summering.
     *
     * @throws IllegalArgumentException hvis enhederne ikke kan omregnes (fx g til ml)
     */
    public BigDecimal convert(BigDecimal amount, Unit to) {
        if (!canConvert(to)) {
            throw new IllegalArgumentException("Kan ikke omregne " + this + " til " + to);
        }
        if (to == this) {
            return amount;
        }
        return amount.multiply(factor).divide(to.factor, MathContext.DECIMAL64);
    }
}
