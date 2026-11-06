package dk.rrhub.madplan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AliasRequest(
        @NotBlank(message = "Skriv et andet navn for varen.")
        @Size(max = 100, message = "Navnet må højst være 100 tegn.")
        String alias) {

    public AliasRequest {
        alias = alias == null ? null : alias.strip();
    }
}
