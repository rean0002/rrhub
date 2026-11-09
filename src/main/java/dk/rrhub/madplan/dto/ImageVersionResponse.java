package dk.rrhub.madplan.dto;

/**
 * Svaret på {@code PUT /api/recipes/{id}/image}.
 *
 * @param imageVersion bruges som ?v= til billedet; samme værdi som i opskriftens imageVersion
 */
public record ImageVersionResponse(long imageVersion) {
}
