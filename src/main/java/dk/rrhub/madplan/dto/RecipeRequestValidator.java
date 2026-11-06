package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.Unit;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.List;

/**
 * Reglerne for en ingrediens, der går på tværs af felter, så fejlen står ved det rigtige felt, fx
 * {@code ingredients[3].stepIndex}. Samme regler som CHECK på recipe_ingredient i schema.sql:
 * <ul>
 *   <li>et interval kræver en mængde, og den laveste værdi skal være mindre end mængden ("3-4");</li>
 *   <li>en enhed kræver en mængde;</li>
 *   <li>enhed og ord (unitLabel) sammen kun ved pakker: "1 bundt" er PK + "bundt", men "2 dl fed" er ugyldigt;</li>
 *   <li>stepIndex er null eller et af opskriftens trin (0 til antal trin - 1).</li>
 * </ul>
 */
public class RecipeRequestValidator implements ConstraintValidator<ValidRecipe, RecipeRequest> {

    @Override
    public boolean isValid(RecipeRequest recipe, ConstraintValidatorContext context) {
        if (recipe == null) {
            return true;
        }
        List<RecipeIngredientRequest> ingredients = recipe.ingredients();
        int stepCount = recipe.steps().size();
        boolean valid = true;
        context.disableDefaultConstraintViolation();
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
            Integer stepIndex = ingredient.stepIndex();
            if (stepIndex != null && (stepIndex < 0 || stepIndex >= stepCount)) {
                valid = fail(context, i, "stepIndex", "Trinnet findes ikke.");
            }
        }
        return valid;
    }

    private static boolean fail(ConstraintValidatorContext context, int index, String field, String message) {
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode("ingredients")
                .addPropertyNode(field).inIterable().atIndex(index)
                .addConstraintViolation();
        return false;
    }
}
