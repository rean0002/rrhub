package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;

import static dk.rrhub.madplan.dto.Decimals.plain;

/** En vare i listen (uden aliasser). packageSize er uden overflødige nuller: 500, ikke 500.000. */
public record ItemSummary(Integer id, String name, Integer departmentId, Unit unit, BigDecimal packageSize,
                          String packageLabel, @JsonProperty("isStaple") boolean isStaple) {
    public static ItemSummary of(Item i) {
        return new ItemSummary(i.getId(), i.getName(), i.getDepartment().getId(), i.getUnit(),
                plain(i.getPackageSize()), i.getPackageLabel(), i.isStaple());
    }
}
