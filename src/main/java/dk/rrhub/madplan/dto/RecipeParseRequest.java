package dk.rrhub.madplan.dto;

import jakarta.validation.constraints.Size;

/**
 * De tre felter i opskriftsformularen. For lange tekster afvises her, før parseren kører. Parseren tjekker
 * desuden antallet af ingredienslinjer (højst 200). Kontroltegn fjernes, men linjeskift beholdes (se {@link Texts}).
 */
public record RecipeParseRequest(
        @Size(max = 300, message = "Titlen er for lang.")
        String name,
        @Size(max = 10_000, message = "Ingredienserne er for lange. Der må højst være 10.000 tegn.")
        String ingredientsText,
        @Size(max = 10_000, message = "Fremgangsmåden er for lang. Der må højst være 10.000 tegn.")
        String stepsText) {

    public RecipeParseRequest {
        name = Texts.singleLine(name);
        ingredientsText = Texts.multiLine(ingredientsText);
        stepsText = Texts.multiLine(stepsText);
    }
}
