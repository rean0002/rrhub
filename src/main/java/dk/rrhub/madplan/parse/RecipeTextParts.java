package dk.rrhub.madplan.parse;

import java.util.List;

/**
 * En hel opskriftstekst (fx en TikTok-tekst) delt op af {@link RecipeTextSplitter}, klar til formularens felter.
 *
 * @param name            rettens navn, eller null hvis teksten ikke har et genkendeligt navn
 * @param servings        antal portioner (1-50), eller null
 * @param ingredientsText ingredienslinjerne, én pr. linje, med gruppeoverskrifter ("Sauce:"); tom uden ingredienser
 * @param stepsText       fremgangsmåden, som StepParser kan læse; tom uden trin
 * @param notes           tips efter det sidste nummererede trin, ét afsnit pr. linje, eller null
 * @param skippedLines    linjerne før opskriften (intro), som er sprunget over; aldrig null
 */
public record RecipeTextParts(
        String name,
        Integer servings,
        String ingredientsText,
        String stepsText,
        String notes,
        List<String> skippedLines) {

    public RecipeTextParts {
        skippedLines = List.copyOf(skippedLines);
    }
}
