package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Objects;

/**
 * {@code PUT /api/weeks/{weekStart}/days/{dayOfWeek}}: dagen er hjemme. Kun de felter, der sendes, ændres, så to, der
 * planlægger samme dag på én gang, ikke overskriver hinandens felter (fx personer og ret).
 *
 * <ul>
 *   <li><b>Felt udeladt:</b> dagens nuværende værdi beholdes (en ny dag: standardantal personer og intet valgt).</li>
 *   <li><b>{@code "recipeId": 7}</b> sætter retten og fjerner rester. <b>{@code "leftoversFromDay": 1}</b> sætter
 *       rester og fjerner retten. En dag kan kun være én af delene, så begge med en værdi giver 400.</li>
 *   <li><b>{@code "recipeId": null}</b> fjerner retten, og <b>{@code "leftoversFromDay": null}</b> fjerner resterne.
 *       Dagen bliver tom (hjemme, intet valgt), hvis det var det, den havde.</li>
 *   <li><b>{@code "persons": null}</b> giver 400, fordi personer ikke kan fjernes.</li>
 *   <li><b>{@code "adjustments": [...]}</b> (trin 7e) erstatter dagens tilpasning med listen; {@code []} fjerner den.
 *       Udeladt betyder uændret, så en side åbnet før trin 7e (der aldrig sender feltet) ikke sletter en tilpasning.
 *       {@code "adjustments": null} giver 400. Skifter dagen ret i samme PUT, gælder listen den nye ret; skifter den
 *       ret uden listen, slettes tilpasningen. En tom liste på en dag uden egen ret ændrer ingenting.</li>
 *   <li><b>{@code "adjustmentsForRecipeId": 13}</b> (valgfri) er retten, arket tilpassede. Har dagen en anden ret, når
 *       PUT kommer frem, giver den 409, så en tilpasning (også kun tilføjede linjer) aldrig lander på en anden ret.</li>
 * </ul>
 *
 * Jackson kalder setterne, også med null, når et felt står i JSON'en, og aldrig, når det mangler. Derfor kan klassen
 * skelne "ikke sendt" fra "sendt som null", hvad en record ikke kan.
 */
public final class PlanDayRequest {

    @Min(value = 1, message = "Antal personer skal være mellem 1 og 20.")
    @Max(value = 20, message = "Antal personer skal være mellem 1 og 20.")
    private Integer persons;
    private boolean personsSent;

    private Integer recipeId;
    private boolean recipeIdSent;

    @Min(value = 1, message = "Vælg en dag fra mandag til søndag.")
    @Max(value = 7, message = "Vælg en dag fra mandag til søndag.")
    private Integer leftoversFromDay;
    private boolean leftoversFromDaySent;

    @Valid
    @Size(max = 100, message = "Der er for mange ændringer på dagen.")
    private List<AdjustmentRequest> adjustments;
    private boolean adjustmentsSent;

    private Integer adjustmentsForRecipeId;

    public PlanDayRequest() {
    }

    /** Kun personer; retten eller resterne beholdes. */
    public static PlanDayRequest persons(int persons) {
        return new PlanDayRequest().withPersons(persons);
    }

    /** Sætter retten (null fjerner den). */
    public static PlanDayRequest recipe(Integer recipeId) {
        return new PlanDayRequest().withRecipeId(recipeId);
    }

    /** Sætter rester (null fjerner dem). */
    public static PlanDayRequest leftovers(Integer fromDay) {
        return new PlanDayRequest().withLeftoversFromDay(fromDay);
    }

    public PlanDayRequest withPersons(Integer persons) {
        setPersons(persons);
        return this;
    }

    public PlanDayRequest withRecipeId(Integer recipeId) {
        setRecipeId(recipeId);
        return this;
    }

    public PlanDayRequest withLeftoversFromDay(Integer leftoversFromDay) {
        setLeftoversFromDay(leftoversFromDay);
        return this;
    }

    public PlanDayRequest withAdjustments(List<AdjustmentRequest> adjustments) {
        setAdjustments(adjustments);
        return this;
    }

    @JsonProperty("adjustments")
    public void setAdjustments(List<AdjustmentRequest> adjustments) {
        this.adjustments = adjustments;
        this.adjustmentsSent = true;
    }

    /** Retten, arket tilpassede (trin 7e). Valgfri; er den ikke dagens ret, giver PUT 409. */
    @JsonProperty("adjustmentsForRecipeId")
    public void setAdjustmentsForRecipeId(Integer adjustmentsForRecipeId) {
        this.adjustmentsForRecipeId = adjustmentsForRecipeId;
    }

    public PlanDayRequest withAdjustmentsForRecipeId(Integer recipeId) {
        setAdjustmentsForRecipeId(recipeId);
        return this;
    }

    public Integer adjustmentsForRecipeId() {
        return adjustmentsForRecipeId;
    }

    @JsonProperty("persons")
    public void setPersons(Integer persons) {
        this.persons = persons;
        this.personsSent = true;
    }

    @JsonProperty("recipeId")
    public void setRecipeId(Integer recipeId) {
        this.recipeId = recipeId;
        this.recipeIdSent = true;
    }

    @JsonProperty("leftoversFromDay")
    public void setLeftoversFromDay(Integer leftoversFromDay) {
        this.leftoversFromDay = leftoversFromDay;
        this.leftoversFromDaySent = true;
    }

    /** Personer, eller null, hvis feltet ikke er sendt (eller er sendt som null, se {@link #personsSentAsNull()}). */
    public Integer persons() {
        return persons;
    }

    /** {@code "persons": null} er sendt. Giver 400. */
    @JsonIgnore
    public boolean personsSentAsNull() {
        return personsSent && persons == null;
    }

    public Integer recipeId() {
        return recipeId;
    }

    @JsonIgnore
    public boolean recipeIdSent() {
        return recipeIdSent;
    }

    public Integer leftoversFromDay() {
        return leftoversFromDay;
    }

    @JsonIgnore
    public boolean leftoversFromDaySent() {
        return leftoversFromDaySent;
    }

    /** Dagens nye tilpasning, eller null, hvis feltet ikke er sendt (eller er sendt som null). */
    public List<AdjustmentRequest> adjustments() {
        return adjustments;
    }

    @JsonIgnore
    public boolean adjustmentsSent() {
        return adjustmentsSent;
    }

    /** {@code "adjustments": null} er sendt. Giver 400. */
    @JsonIgnore
    public boolean adjustmentsSentAsNull() {
        return adjustmentsSent && adjustments == null;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PlanDayRequest r && personsSent == r.personsSent && recipeIdSent == r.recipeIdSent
                && leftoversFromDaySent == r.leftoversFromDaySent && Objects.equals(persons, r.persons)
                && Objects.equals(recipeId, r.recipeId) && Objects.equals(leftoversFromDay, r.leftoversFromDay)
                && adjustmentsSent == r.adjustmentsSent && Objects.equals(adjustments, r.adjustments)
                && Objects.equals(adjustmentsForRecipeId, r.adjustmentsForRecipeId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(persons, personsSent, recipeId, recipeIdSent, leftoversFromDay, leftoversFromDaySent,
                adjustments, adjustmentsSent, adjustmentsForRecipeId);
    }

    @Override
    public String toString() {
        return "PlanDayRequest[persons=" + (personsSent ? persons : "-") + ", recipeId="
                + (recipeIdSent ? recipeId : "-") + ", leftoversFromDay="
                + (leftoversFromDaySent ? leftoversFromDay : "-") + ", adjustments="
                + (adjustmentsSent ? adjustments : "-") + "]";
    }
}
