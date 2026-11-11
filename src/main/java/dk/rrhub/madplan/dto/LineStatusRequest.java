package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.LineStatus;
import jakarta.validation.constraints.NotNull;

/** {@code PATCH /api/shopping-list-lines/{id}}: linjens nye status. En ukendt værdi giver 400. */
public record LineStatusRequest(
        @NotNull(message = "Vælg OPEN, HAVE eller BOUGHT.")
        LineStatus status) {
}
