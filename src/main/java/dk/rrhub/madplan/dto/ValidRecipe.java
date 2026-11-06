package dk.rrhub.madplan.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Reglerne på tværs af felter i en opskrift, se {@link RecipeRequestValidator}. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = RecipeRequestValidator.class)
public @interface ValidRecipe {

    String message() default "Ret de markerede felter.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
