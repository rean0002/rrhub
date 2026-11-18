package dk.rrhub.madplan.parse;

import dk.rrhub.core.exception.InvalidInputException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Samler forhåndsvisningen af en opskrift: ingredienser (regel 1-7), trin og tips (regel 8-10) og den
 * automatiske kobling mellem dem (regel 11). Bruges af {@code POST /api/recipes/parse}. Deler også en hel indsat
 * tekst i formularens felter (regel 12-17) til {@code POST /api/recipes/split}.
 */
@Service
public class RecipeParseService {

    private final IngredientParseService ingredientParseService;
    private final StepParser stepParser = new StepParser();
    private final RecipeTextSplitter splitter = new RecipeTextSplitter();

    public RecipeParseService(IngredientParseService ingredientParseService) {
        this.ingredientParseService = ingredientParseService;
    }

    /**
     * @throws InvalidInputException (400) hvis et af felterne er for langt; tjekkes før kataloget hentes
     */
    public RecipeParseResult parse(String ingredientsText, String stepsText) {
        try {
            StepParser.checkSize(stepsText);
        } catch (IllegalArgumentException e) {
            throw new InvalidInputException("stepsText", e.getMessage());
        }
        IngredientParseService.WithCatalog parsed = ingredientParseService.parseWithCatalog(ingredientsText);
        List<ParsedIngredient> ingredients = parsed.ingredients();
        ParsedSteps parsedSteps = stepParser.parse(stepsText);
        List<List<Integer>> stepIndexes = StepLinker.link(ingredients, parsedSteps.steps(), parsed.namesByItemId());

        List<LinkedIngredient> linked = new ArrayList<>();
        int unknown = 0;
        for (int i = 0; i < ingredients.size(); i++) {
            ParsedIngredient ingredient = ingredients.get(i);
            linked.add(LinkedIngredient.of(ingredient, stepIndexes.get(i)));
            // En del-opskrift ("1 portion guacamole") har ingen vare, men skal ikke tjekkes
            if (ingredient.itemId() == null && ingredient.componentRecipeId() == null) {
                unknown++;
            }
        }
        List<ParsedStep> steps = parsedSteps.steps().stream().map(ParsedStep::new).toList();
        return new RecipeParseResult(linked, steps, parsedSteps.notes(), unknown);
    }

    /**
     * En hel indsat tekst delt i navn, portioner, ingredienser, trin og tips. Rører ikke kataloget.
     *
     * @throws InvalidInputException (400) hvis teksten er for lang
     */
    public RecipeTextParts split(String text) {
        if (RecipeTextSplitter.isTooLong(text)) {
            throw new InvalidInputException("text", RecipeTextSplitter.TOO_LONG);
        }
        return splitter.split(text);
    }
}
