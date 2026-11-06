package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;

/** Det, en vare består af (navn og pakkeord er allerede trimmet, se ItemRequest). */
public record ItemData(String name, Integer departmentId, Unit unit, BigDecimal packageSize,
                       String packageLabel, boolean staple) {
}
