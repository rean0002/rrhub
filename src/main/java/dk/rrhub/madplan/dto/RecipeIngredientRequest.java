package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.Unit;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Én ingrediens i en opskrift, som forhåndsvisningen viser den. Tekster trimmes, og tomme valgfrie tekster bliver
 * null. Reglerne, der går på tværs af felter (interval, enhed og label, stepIndex), tjekkes af
 * {@link RecipeRequestValidator}, og at varen hører til husstanden, tjekkes af servicen.
 *
 * @param itemId    varen i kataloget, eller null for en ukendt vare
 * @param stepIndex index i opskriftens {@code steps}, eller null
 */
public record RecipeIngredientRequest(
        @NotBlank(message = "Ingrediensens tekst mangler.")
        @Size(max = 200, message = "Ingrediensens tekst må højst være 200 tegn.")
        String rawText,
        @Size(max = 60, message = "Gruppens navn må højst være 60 tegn.")
        String group,
        @DecimalMin(value = "0", inclusive = false, message = "Mængden skal være større end 0.")
        @DecimalMax(value = "9999999", message = "Mængden er for stor.")
        @Digits(integer = 7, fraction = 3, message = "Mængden må højst have 3 decimaler.")
        BigDecimal amountMin,
        @DecimalMin(value = "0", inclusive = false, message = "Mængden skal være større end 0.")
        @DecimalMax(value = "9999999", message = "Mængden er for stor.")
        @Digits(integer = 7, fraction = 3, message = "Mængden må højst have 3 decimaler.")
        BigDecimal amount,
        Unit unit,
        @Size(max = 20, message = "Ordet må højst være 20 tegn.")
        String unitLabel,
        @NotBlank(message = "Skriv ingrediensens navn.")
        @Size(max = 100, message = "Navnet må højst være 100 tegn.")
        String name,
        @Size(max = 100, message = "Noten må højst være 100 tegn.")
        String note,
        Integer itemId,
        Integer stepIndex) {

    public RecipeIngredientRequest {
        rawText = rawText == null ? null : rawText.strip();
        name = name == null ? null : name.strip();
        group = blankToNull(group);
        unitLabel = blankToNull(unitLabel);
        note = blankToNull(note);
    }

    public RecipeIngredient.Data toData() {
        return new RecipeIngredient.Data(group, rawText, name, amountMin, amount, unit, unitLabel, note);
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
