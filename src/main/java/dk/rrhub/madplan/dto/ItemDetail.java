package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;
import java.util.List;

import static dk.rrhub.madplan.dto.Decimals.plain;

/** En vare med aliasser (GET /api/items/{id} og svaret på POST/PUT). */
public record ItemDetail(Integer id, String name, Integer departmentId, String departmentName, Unit unit,
                         BigDecimal packageSize, String packageLabel, @JsonProperty("isStaple") boolean isStaple,
                         List<AliasResponse> aliases) {
    public static ItemDetail of(Item i) {
        return new ItemDetail(i.getId(), i.getName(), i.getDepartment().getId(), i.getDepartment().getName(),
                i.getUnit(), plain(i.getPackageSize()), i.getPackageLabel(), i.isStaple(),
                i.getAliases().stream().map(AliasResponse::of).toList());
    }
}
