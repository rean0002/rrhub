package dk.rrhub.madplan.dto;

import java.util.List;

/**
 * Et trin i {@code GET /api/recipes/{id}}.
 *
 * @param position      0 for første trin (samme som ingrediensernes stepIndexes)
 * @param ingredientIds de ingredienser, der er koblet til trinnet, i ingredienslistens rækkefølge. En ingrediens
 *                      kan stå ved flere trin
 * @param mentions      hvor teksten nævner dem, sorteret efter start. Koblede ingredienser, som teksten ikke
 *                      nævner, står kun i {@code ingredientIds}
 */
public record RecipeStepResponse(int position, String text, List<Integer> ingredientIds,
                                 List<MentionResponse> mentions) {
}
