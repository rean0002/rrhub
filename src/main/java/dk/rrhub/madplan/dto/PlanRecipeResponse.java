package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.Recipe;

/**
 * Retten på en dag i ugeplanen. Farvefladen regnes ud fra {@code id} i browseren, som andre steder.
 *
 * @param imageVersion ?v= til billedet, eller null uden billede
 */
public record PlanRecipeResponse(Integer id, String name, int servings, Long imageVersion) {

    public static PlanRecipeResponse of(Recipe r) {
        return new PlanRecipeResponse(r.getId(), r.getName(), r.getServings(), RecipeSummary.imageVersion(r));
    }
}
