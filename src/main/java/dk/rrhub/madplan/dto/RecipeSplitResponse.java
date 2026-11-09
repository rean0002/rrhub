package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.parse.RecipeTextParts;

import java.util.List;

/**
 * Svaret fra {@code POST /api/recipes/split}: teksten delt i formularens felter. Frontenden udfylder felterne og kalder
 * derefter {@code POST /api/recipes/parse} som altid, så opdelingen kan rettes, før der gemmes.
 *
 * @param name         navnet, eller null hvis teksten ikke har et (så skal det skrives)
 * @param servings     portioner, eller null
 * @param notes        tips, eller null
 * @param skippedLines intro-linjerne før opskriften, som er sprunget over
 */
public record RecipeSplitResponse(String name, Integer servings, String ingredientsText, String stepsText,
                                  String notes, List<String> skippedLines) {

    public static RecipeSplitResponse of(RecipeTextParts parts) {
        return new RecipeSplitResponse(parts.name(), parts.servings(), parts.ingredientsText(), parts.stepsText(),
                parts.notes(), parts.skippedLines());
    }
}
