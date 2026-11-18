package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.parse.IngredientParser;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Én ingrediens i en opskrift, som forhåndsvisningen viser den. Tekster trimmes og renses for kontroltegn (se
 * {@link Texts}), og tomme valgfrie tekster bliver null. Reglerne, der går på tværs af felter (interval, enhed og
 * label, stepIndexes), tjekkes af {@link RecipeRequestValidator}, og at varen hører til husstanden, tjekkes af
 * servicen.
 *
 * @param itemId    varen i kataloget, eller null for en ukendt vare
 * @param stepIndexes de trin, ingrediensen bruges i, som index i opskriftens {@code steps} (0 er første trin). Tom
 *                    eller null: intet trin. Samme index to gange tæller som ét
 * @param componentRecipeId del-opskriften ("1 portion guacamole", trin 6h), eller null. Så er {@code amount} antal
 *                          gange, og der må ikke være vare, enhed eller interval. Gemmes med unitLabel "portion"
 * @param choosable linjen hører til en "vælg selv"-gruppe ("Fyld (vælg):", trin 7d). Skal altid stå der: mangler
 *                  feltet (en side åbnet før trin 7d), afvises hele opskriften (RecipeRequestValidator), så en
 *                  markering aldrig forsvinder stille. Kun med en gruppe, og ens for alle linjer i gruppen
 * @param legacyStepIndex det gamle felt {@code stepIndex} (ét trin), som en side åbnet før 18. nov. stadig sender.
 *                        Står det der (også som null), afvises hele opskriften (RecipeRequestValidator), så
 *                        trinkoblingerne ikke forsvinder stille. Null, når feltet mangler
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
        @Size(max = 100, message = "Der må højst være 100 koblinger til trin.")
        List<Integer> stepIndexes,
        Integer componentRecipeId,
        Boolean choosable,
        @JsonProperty("stepIndex")
        JsonNode legacyStepIndex) {

    public RecipeIngredientRequest {
        rawText = Texts.singleLine(rawText);
        name = Texts.singleLine(name);
        group = Texts.singleLineOrNull(group);
        unitLabel = Texts.singleLineOrNull(unitLabel);
        note = Texts.singleLineOrNull(note);
        stepIndexes = stepIndexes == null ? List.of() : stepIndexes;
    }

    /** Uden det gamle felt {@code stepIndex}, som kun en forældet side sender. */
    public RecipeIngredientRequest(String rawText, String group, BigDecimal amountMin, BigDecimal amount, Unit unit,
                                   String unitLabel, String name, String note, Integer itemId,
                                   List<Integer> stepIndexes, Integer componentRecipeId, Boolean choosable) {
        this(rawText, group, amountMin, amount, unit, unitLabel, name, note, itemId, stepIndexes, componentRecipeId,
                choosable, null);
    }

    /** Ikke i en "vælg selv"-gruppe. */
    public RecipeIngredientRequest(String rawText, String group, BigDecimal amountMin, BigDecimal amount, Unit unit,
                                   String unitLabel, String name, String note, Integer itemId,
                                   List<Integer> stepIndexes, Integer componentRecipeId) {
        this(rawText, group, amountMin, amount, unit, unitLabel, name, note, itemId, stepIndexes, componentRecipeId,
                Boolean.FALSE);
    }

    /** Om linjen er i en "vælg selv"-gruppe; false, når feltet mangler (afvises af RecipeRequestValidator). */
    public boolean inChoosableGroup() {
        return Boolean.TRUE.equals(choosable);
    }

    /** Ingrediensens egne felter. En del-opskrift får altid unitLabel "portion" (se schema.sql). */
    public RecipeIngredient.Data toData() {
        String label = componentRecipeId == null ? unitLabel : IngredientParser.PORTION;
        return new RecipeIngredient.Data(group, rawText, name, amountMin, amount, unit, label, note,
                inChoosableGroup());
    }
}
