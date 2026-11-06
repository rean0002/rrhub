package dk.rrhub.madplan.parse;

import java.util.List;

/**
 * Forhåndsvisningen af en opskrift, som {@code POST /api/recipes/parse} skal svare med (endpointet kommer i
 * trin 5/6b). Titlen og "| 4 personer" klares i frontend og er derfor ikke med her.
 *
 * @param ingredients  ingredienserne i rækkefølge med deres trin
 * @param steps        trinene uden nummerering og med °F omregnet
 * @param notes        tips flyttet fra fremgangsmåden, eller null
 * @param unknownCount antal ingredienser uden en vare i kataloget ("1 skal tjekkes")
 */
public record RecipeParseResult(
        List<LinkedIngredient> ingredients,
        List<ParsedStep> steps,
        String notes,
        int unknownCount) {

    public RecipeParseResult {
        ingredients = List.copyOf(ingredients);
        steps = List.copyOf(steps);
    }
}
