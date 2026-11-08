package dk.rrhub.madplan.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Opret eller ret en opskrift ({@code POST /api/recipes} og {@code PUT /api/recipes/{id}}). PUT erstatter alle trin
 * og ingredienser. Tekster trimmes og renses for kontroltegn (se {@link Texts}), og en tom kilde eller tomme noter
 * bliver null. Manglende lister er tomme.
 */
@ValidRecipe
public record RecipeRequest(
        @NotBlank(message = "Skriv rettens navn.")
        @Size(max = 150, message = "Navnet må højst være 150 tegn.")
        String name,
        @NotNull(message = "Skriv antal personer.")
        @Min(value = 1, message = "Antal personer skal være mellem 1 og 50.")
        @Max(value = 50, message = "Antal personer skal være mellem 1 og 50.")
        Integer servings,
        @Size(max = 500, message = "Linket må højst være 500 tegn.")
        @Pattern(regexp = "https?://\\S+", message = "Linket skal starte med http:// eller https://.")
        String sourceUrl,
        @Size(max = 10_000, message = "Noterne må højst være 10.000 tegn.")
        String notes,
        @Size(max = 100, message = "Der må højst være 100 trin.")
        List<@NotNull(message = "Et trin mangler.") @Valid StepRequest> steps,
        @Size(max = 200, message = "Der må højst være 200 ingredienser.")
        List<@NotNull(message = "En ingrediens mangler.") @Valid RecipeIngredientRequest> ingredients) {

    public RecipeRequest {
        name = Texts.singleLine(name);
        sourceUrl = Texts.singleLineOrNull(sourceUrl);
        notes = Texts.multiLineOrNull(notes);
        steps = steps == null ? List.of() : steps;
        ingredients = ingredients == null ? List.of() : ingredients;
    }
}
