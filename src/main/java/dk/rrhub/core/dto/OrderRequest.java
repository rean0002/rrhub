package dk.rrhub.core.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Afdelingernes id'er i den ønskede rækkefølge. */
public record OrderRequest(
        @NotEmpty(message = "Angiv afdelingernes rækkefølge.")
        @Size(max = 100, message = "For mange afdelinger.")
        List<@NotNull(message = "Et id mangler.") Integer> ids) {
}
