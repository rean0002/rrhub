package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import dk.rrhub.madplan.model.Unit;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** Opret eller ret en vare. Navn og pakkeord trimmes, før de valideres. Et tomt pakkeord bliver null. */
public record ItemRequest(
        @NotBlank(message = "Skriv varens navn.")
        @Size(max = 100, message = "Navnet må højst være 100 tegn.")
        String name,
        @NotNull(message = "Vælg en afdeling.")
        Integer departmentId,
        @NotNull(message = "Vælg en enhed.")
        Unit unit,
        @DecimalMin(value = "0", inclusive = false, message = "Pakkestørrelsen skal være større end 0.")
        @Digits(integer = 7, fraction = 3, message = "Pakkestørrelsen må højst have 7 cifre før og 3 efter kommaet.")
        BigDecimal packageSize,
        @Size(max = 20, message = "Pakkeordet må højst være 20 tegn.")
        String packageLabel,
        @JsonProperty("isStaple")
        Boolean isStaple) {

    public ItemRequest {
        name = name == null ? null : name.strip();
        packageLabel = packageLabel == null || packageLabel.isBlank() ? null : packageLabel.strip();
    }

    public ItemData toData() {
        return new ItemData(name, departmentId, unit, packageSize, packageLabel, Boolean.TRUE.equals(isStaple));
    }
}
