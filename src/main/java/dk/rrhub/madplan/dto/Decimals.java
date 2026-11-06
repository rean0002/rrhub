package dk.rrhub.madplan.dto;

import java.math.BigDecimal;

/** Fælles for svarene ItemSummary og ItemDetail: tal uden overflødige nuller (500, ikke 500.000). */
final class Decimals {

    private Decimals() {
    }

    static BigDecimal plain(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
