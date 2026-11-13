package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Hele opskriften ({@code GET /api/recipes/{id}} og svaret på POST/PUT).
 *
 * @param imageVersion bruges som ?v= til billedet (trin 6d); null uden billede
 * @param unknownCount antal ingredienser uden vare i kataloget (del-opskrifter tæller ikke med)
 * @param components   del-opskrifterne, som ingredienserne bruger ({@code componentRecipeId}), i den rækkefølge de
 *                     først nævnes. Kun ét niveau; tom uden del-opskrifter
 */
public record RecipeDetail(Integer id, String name, int servings, String sourceUrl, String notes,
                           @JsonProperty("isFavorite") boolean isFavorite, Long imageVersion,
                           List<RecipeIngredientResponse> ingredients, List<RecipeStepResponse> steps,
                           int unknownCount, List<RecipeComponentResponse> components) {

    /** Uden del-opskrifter. */
    public RecipeDetail(Integer id, String name, int servings, String sourceUrl, String notes, boolean isFavorite,
                        Long imageVersion, List<RecipeIngredientResponse> ingredients,
                        List<RecipeStepResponse> steps, int unknownCount) {
        this(id, name, servings, sourceUrl, notes, isFavorite, imageVersion, ingredients, steps, unknownCount,
                List.of());
    }
}
