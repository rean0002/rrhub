package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.parse.LinkedIngredient;
import dk.rrhub.madplan.parse.ParsedStep;
import dk.rrhub.madplan.parse.RecipeParseResult;

import java.util.List;

/**
 * Forhåndsvisningen fra {@code POST /api/recipes/parse}. {@code name} sendes tilbage uændret, og {@code servings}
 * er altid null: titelreglen "… | 4 personer" klares i frontend.
 */
public record RecipeParseResponse(String name, Integer servings, List<LinkedIngredient> ingredients,
                                  List<ParsedStep> steps, String notes, int unknownCount) {

    public static RecipeParseResponse of(String name, RecipeParseResult result) {
        return new RecipeParseResponse(name, null, result.ingredients(), result.steps(), result.notes(),
                result.unknownCount());
    }
}
