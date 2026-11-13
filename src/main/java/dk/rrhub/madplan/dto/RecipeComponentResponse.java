package dk.rrhub.madplan.dto;

import java.util.List;

/**
 * En del-opskrift i {@code GET /api/recipes/{id}} ({@code components}, trin 6h). Ingredienser og trin står, som de
 * gør i del-opskriftens egen {@link RecipeDetail} (uskalerede, med {@code mentions}). "1 portion" er hele
 * del-opskriften lavet én gang til rettens portioner, så skaleringen er
 * {@code mængde × gange × personer / rettens servings}; del-opskriftens egne {@code servings} bruges ikke til den.
 *
 * @param servings del-opskriftens egne portioner, kun til visning og et link til den
 */
public record RecipeComponentResponse(Integer recipeId, String name, int servings,
                                      List<RecipeIngredientResponse> ingredients, List<RecipeStepResponse> steps,
                                      String notes) {
}
