package dk.rrhub.madplan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Ét trin i en opskrift. Teksten trimmes, og kontroltegn fjernes (se {@link Texts}). */
public record StepRequest(
        @NotBlank(message = "Skriv trinnets tekst.")
        @Size(max = 2000, message = "Et trin må højst være 2.000 tegn.")
        String text) {

    public StepRequest {
        text = Texts.singleLine(text);
    }
}
