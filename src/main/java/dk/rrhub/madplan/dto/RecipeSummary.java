package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import dk.rrhub.madplan.model.Recipe;

/**
 * En opskrift i listen ({@code GET /api/recipes}).
 *
 * @param imageVersion bruges som ?v= til billedet (trin 6d); null uden billede
 * @param unknownCount antal ingredienser uden vare i kataloget ("1 skal tjekkes")
 */
public record RecipeSummary(Integer id, String name, int servings, @JsonProperty("isFavorite") boolean isFavorite,
                            Long imageVersion, int unknownCount) {

    public static RecipeSummary of(Recipe r, int unknownCount) {
        return new RecipeSummary(r.getId(), r.getName(), r.getServings(), r.isFavorite(), imageVersion(r),
                unknownCount);
    }

    /** Billedets version til ?v=, eller null uden billede. */
    public static Long imageVersion(Recipe r) {
        return r.getImageUpdatedAt() == null ? null : r.getImageUpdatedAt().toInstant().toEpochMilli();
    }
}
