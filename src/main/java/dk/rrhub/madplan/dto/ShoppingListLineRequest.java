package dk.rrhub.madplan.dto;

import jakarta.validation.constraints.Size;

/**
 * {@code POST /api/weeks/{weekStart}/shopping-list/lines}: en linje tilføjet i hånden. Teksten trimmes og renses for
 * kontroltegn (se {@link Texts}); en tom tekst bliver null. Der skal være en tekst eller en vare (tjekkes i
 * ShoppingListService). Uden afdeling bruges varens, og ellers Kolonial.
 */
public record ShoppingListLineRequest(
        @Size(max = 150, message = "Teksten må højst være 150 tegn.")
        String text,
        Integer itemId,
        Integer departmentId) {

    public ShoppingListLineRequest {
        text = Texts.singleLineOrNull(text);
    }
}
