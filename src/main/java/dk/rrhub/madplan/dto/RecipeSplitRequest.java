package dk.rrhub.madplan.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Hele teksten fra en opskrift (fx en TikTok-tekst), som {@code POST /api/recipes/split} deler i formularens felter.
 * Kontroltegn fjernes, men linjeskift beholdes (se {@link Texts}). Grænsen er de to tekstfelter tilsammen.
 */
public record RecipeSplitRequest(
        @NotBlank(message = "Indsæt teksten fra opskriften.")
        @Size(max = 20_000, message = "Teksten er for lang. Der må højst være 20.000 tegn.")
        String text) {

    public RecipeSplitRequest {
        text = Texts.multiLine(text);
    }
}
