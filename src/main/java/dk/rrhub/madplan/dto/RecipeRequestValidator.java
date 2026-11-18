package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.Unit;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reglerne for en ingrediens, der går på tværs af felter, så fejlen står ved det rigtige felt, fx
 * {@code ingredients[3].stepIndexes}. Samme regler som CHECK på recipe_ingredient i schema.sql:
 * <ul>
 *   <li>et interval kræver en mængde, og den laveste værdi skal være mindre end mængden ("3-4");</li>
 *   <li>en enhed kræver en mængde;</li>
 *   <li>enhed og ord (unitLabel) sammen kun ved pakker: "1 bundt" er PK + "bundt", men "2 dl fed" er ugyldigt;</li>
 *   <li>hvert tal i stepIndexes er et af opskriftens trin (0 til antal trin - 1); samme tal to gange er tilladt og
 *       tæller som ét (RecipeService);</li>
 *   <li>en del-opskrift (componentRecipeId) har et antal gange og ingen vare, enhed eller interval, og samme
 *       del-opskrift står højst én gang. Fejlen står ved {@code ingredients[i].componentRecipeId}.</li>
 *   <li>"vælg selv" (choosable, trin 7d) kun på en linje med gruppe, og ens for alle linjer med samme gruppenavn.
 *       Fejlen står ved {@code ingredients[i].choosable} på den første linje, der afviger. En gruppe med én linje
 *       må godt være "vælg selv" (så er linjen valgfri); formularen viser kun kontakten ved mindst to linjer, eller
 *       når gruppen allerede er "vælg selv". En del-opskrift må stå i en "vælg selv"-gruppe.</li>
 * </ul>
 * Sender en forældet side det gamle felt {@code stepIndex} (før 18. nov. hørte en ingrediens til højst ét trin), afvises
 * hele opskriften med én samlet besked ({@link #STALE_PAGE}) i stedet for feltfejl, så trinkoblingerne aldrig går
 * tabt stille. Den står uden felt, så ApiExceptionHandler bruger den som svarets besked. Det samme sker, når feltet
 * {@code choosable} mangler (en side åbnet før trin 7d), så en "vælg selv"-gruppe ikke bliver almindelig ved gem.
 * <p>At del-opskriften findes i husstanden, ikke er retten selv og kun giver ét niveau, tjekkes af RecipeService.
 */
public class RecipeRequestValidator implements ConstraintValidator<ValidRecipe, RecipeRequest> {

    public static final String STALE_PAGE = "Siden er forældet. Kopiér teksten, og genindlæs siden.";

    @Override
    public boolean isValid(RecipeRequest recipe, ConstraintValidatorContext context) {
        if (recipe == null) {
            return true;
        }
        List<RecipeIngredientRequest> ingredients = recipe.ingredients();
        int stepCount = recipe.steps().size();
        boolean valid = true;
        Set<Integer> components = new HashSet<>();
        Map<String, Boolean> choosableByGroup = new HashMap<>();
        context.disableDefaultConstraintViolation();
        if (ingredients.stream().anyMatch(i -> i != null && (i.legacyStepIndex() != null || i.choosable() == null))) {
            context.buildConstraintViolationWithTemplate(STALE_PAGE).addConstraintViolation();
            return false;
        }
        for (int i = 0; i < ingredients.size(); i++) {
            RecipeIngredientRequest ingredient = ingredients.get(i);
            if (ingredient == null) {
                continue; // @NotNull på listens elementer giver fejlen
            }
            if (ingredient.amountMin() != null && (ingredient.amount() == null
                    || ingredient.amountMin().compareTo(ingredient.amount()) >= 0)) {
                valid = fail(context, i, "amountMin", "Den laveste mængde skal være mindre end den højeste.");
            }
            if (ingredient.unit() != null && ingredient.amount() == null) {
                valid = fail(context, i, "unit", "En enhed kræver en mængde.");
            }
            if (ingredient.unit() != null && ingredient.unitLabel() != null && ingredient.unit() != Unit.PK) {
                valid = fail(context, i, "unitLabel", "Et ord som \"fed\" kan ikke stå sammen med en enhed.");
            }
            if (!validStepIndexes(ingredient.stepIndexes(), stepCount)) {
                valid = fail(context, i, "stepIndexes", "Trinnet findes ikke.");
            }
            String choosable = choosableError(ingredient, choosableByGroup);
            if (choosable != null) {
                valid = fail(context, i, "choosable", choosable);
            }
            String component = componentError(ingredient, components);
            if (component != null) {
                valid = fail(context, i, "componentRecipeId", component);
            }
        }
        return valid;
    }

    /** Alle tal er et af opskriftens trin (ingen null). Bruges også af RecipeService. */
    public static boolean validStepIndexes(List<Integer> stepIndexes, int stepCount) {
        for (Integer index : stepIndexes) {
            if (index == null || index < 0 || index >= stepCount) {
                return false;
            }
        }
        return true;
    }

    /**
     * Fejlen ved "vælg selv", eller null. {@code byGroup} er den første markering pr. gruppenavn på linjerne før; den
     * første linje i gruppen bestemmer.
     */
    private static String choosableError(RecipeIngredientRequest ingredient, Map<String, Boolean> byGroup) {
        boolean choosable = ingredient.inChoosableGroup();
        if (ingredient.group() == null) {
            return choosable ? "Kun en gruppe kan være »vælg selv«. Skriv en overskrift som »Fyld (vælg):«." : null;
        }
        Boolean first = byGroup.putIfAbsent(ingredient.group(), choosable);
        if (first != null && first != choosable) {
            return "Hele gruppen skal være »vælg selv«, eller ingen af linjerne.";
        }
        return null;
    }

    /** Fejlen ved en del-opskrift, eller null. {@code seen} er del-opskrifterne på linjerne før. */
    private static String componentError(RecipeIngredientRequest ingredient, Set<Integer> seen) {
        Integer id = ingredient.componentRecipeId();
        if (id == null) {
            return null;
        }
        if (!seen.add(id)) {
            // Navnet er brugerens tekst og sættes ind i en beskedskabelon, så {, }, $ og \ escapes (se template)
            String name = Texts.capitalized(ingredient.name());
            return (name == null || name.isEmpty() ? "Del-opskriften" : template(name))
                    + " står der allerede. Ret antallet på den første linje i stedet.";
        }
        if (ingredient.itemId() != null) {
            return "En del-opskrift kan ikke også være en vare.";
        }
        if (ingredient.unit() != null) {
            return "En del-opskrift har ingen enhed. Skriv fx »1 portion«.";
        }
        if (ingredient.amount() == null) {
            return "Skriv hvor mange portioner, fx »1 portion«.";
        }
        if (ingredient.amountMin() != null) {
            return "En del-opskrift kan ikke have et interval. Skriv fx »1 portion«.";
        }
        return null;
    }

    /**
     * Brugerens tekst som bogstavelig tekst i en beskedskabelon (Jakarta Validation 6.3.1.1): {@code \}, <code>{</code>,
     * <code>}</code> og {@code $} escapes, så teksten aldrig tolkes som en parameter eller et EL-udtryk.
     */
    static String template(String text) {
        return text.replaceAll("([\\\\{}$])", "\\\\$1");
    }

    private static boolean fail(ConstraintValidatorContext context, int index, String field, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode("ingredients")
                .addPropertyNode(field).inIterable().atIndex(index)
                .addConstraintViolation();
        return false;
    }
}
