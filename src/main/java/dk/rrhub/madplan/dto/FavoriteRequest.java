package dk.rrhub.madplan.dto;

import jakarta.validation.constraints.NotNull;

/** {@code PATCH /api/recipes/{id}/favorite}. */
public record FavoriteRequest(
        @NotNull(message = "Angiv favorite som true eller false.")
        Boolean favorite) {
}
