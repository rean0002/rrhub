package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.AdjustmentKind;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Én ændring i {@code adjustments} i {@code PUT /api/weeks/{weekStart}/days/{dayOfWeek}} (trin 7e). Hvilke felter der
 * skal med, afhænger af {@code kind} (tjekkes i WeekPlanService):
 *
 * <ul>
 *   <li><b>CHOOSE</b> {@code ingredientId}: en linje i en "vælg selv"-gruppe er valgt.</li>
 *   <li><b>REMOVE</b> {@code ingredientId}: linjen er fjernet i dag.</li>
 *   <li><b>CHANGE</b> {@code ingredientId}, {@code amountText} ("200", "1,5", "½", "3-4") og {@code forPersons}: ny
 *       mængde i linjens egen enhed til så mange personer (arket sender dagens personer inkl. rester).</li>
 *   <li><b>ADD</b> {@code text} ("1 dåse majs", tolkes som i formularen), {@code forPersons} og evt. {@code itemId}
 *       (ellers kobles varen som i formularen).</li>
 * </ul>
 *
 * {@code ingredientId} er en linje i dagens ret, som den er nu (fra {@code GET} af dagen eller opskriften). Er retten
 * rettet siden, findes id'et ikke længere, og hele PUT giver 409. Tilpasningen gemmes med linjens gruppe og navn.
 */
public record AdjustmentRequest(
        @NotNull(message = "Vælg, hvad der ændres.")
        AdjustmentKind kind,
        Integer ingredientId,
        @Size(max = 20, message = "Skriv et tal over 0, eller fjern linjen.")
        String amountText,
        @Min(value = 1, message = "Antal personer skal være mellem 1 og 140.")
        @Max(value = 140, message = "Antal personer skal være mellem 1 og 140.")
        Integer forPersons,
        @Size(max = 200, message = "Linjen må højst være 200 tegn.")
        String text,
        Integer itemId) {

    public AdjustmentRequest {
        amountText = Texts.singleLineOrNull(amountText);
        text = Texts.singleLineOrNull(text);
    }

    public static AdjustmentRequest choose(int ingredientId) {
        return new AdjustmentRequest(AdjustmentKind.CHOOSE, ingredientId, null, null, null, null);
    }

    public static AdjustmentRequest remove(int ingredientId) {
        return new AdjustmentRequest(AdjustmentKind.REMOVE, ingredientId, null, null, null, null);
    }

    public static AdjustmentRequest change(int ingredientId, String amountText, int forPersons) {
        return new AdjustmentRequest(AdjustmentKind.CHANGE, ingredientId, amountText, forPersons, null, null);
    }

    public static AdjustmentRequest add(String text, Integer itemId, int forPersons) {
        return new AdjustmentRequest(AdjustmentKind.ADD, null, null, forPersons, text, itemId);
    }
}
