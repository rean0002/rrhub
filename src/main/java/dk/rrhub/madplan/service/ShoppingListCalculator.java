package dk.rrhub.madplan.service;

import dk.rrhub.madplan.model.CalculatedLine;
import dk.rrhub.madplan.model.DayIngredient;
import dk.rrhub.madplan.model.DayVersion;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.TextKey;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.model.Unit.Dimension;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Beregner ugens indkøbsliste ud fra dagene (trin 8, "Regler for indkøbslisten" 2-3 i docs/plan-v1.md).
 * Ren beregning uden database: trin 9 henter dagene med retter, ingredienser og varer og fletter resultatet ind i
 * shopping_list_line.
 *
 * <ul>
 *   <li><b>Dage:</b> kun dage med en ret tæller. Retten skaleres til egne personer plus personerne på de dage, der
 *       spiser rester af den. Restedage, tomme dage og dage, hvis ret er slettet, giver ingenting.</li>
 *   <li><b>Mængde pr. linje:</b> {@code amount × personer / servings}. Ved interval er {@code amount} den høje
 *       værdi.</li>
 *   <li><b>Sum pr. vare</b> i basisenhed (g, ml, stk) med {@link Unit}s faktorer, rundet til 3 decimaler. Har varen
 *       en pakkestørrelse i samme dimension, er pakker {@code ceil(sum / pakkestørrelse)}.</li>
 *   <li><b>PK</b> lægges direkte til pakker. Det, der ikke kan omregnes til varens enhed (ord som "fed", en anden
 *       dimension eller en ingrediens uden mængde), står i teksten og giver mindst 1 pakke.</li>
 *   <li><b>Basisvarer</b> (også vand) kommer aldrig på listen.</li>
 *   <li><b>Ukendte ingredienser</b> (uden vare) bliver fri tekst under Kolonial. Samme navn efter {@link TextKey}
 *       (uden hensyn til store og små bogstaver og mellemrum) lægges sammen.</li>
 *   <li><b>Del-opskrifter</b> (trin 6h, "1 portion guacamole") foldes ud til del-opskriftens ingredienser. "1 portion"
 *       er hele del-opskriften lavet én gang til rettens portioner, så hver af dens ingredienser giver
 *       {@code amount × gange × personer / rettens servings}; del-opskriftens egne servings bruges ikke. Ellers gælder
 *       alle reglerne ovenfor (basisvarer, ukendte, pakker, intervaller), og "fra hvilke retter" viser kun retten.
 *       Findes del-opskriften ikke blandt dem, der er givet med, står linjen som en ukendt ingrediens.</li>
 *   <li><b>Dagens tilpasning</b> (trin 7e): hver ret tæller i dagens version ({@link DayIngredientsCalculator}). I en
 *       "vælg selv"-gruppe tæller kun det valgte (intet valgt giver intet fra gruppen), fjernede linjer tæller ikke,
 *       rettede mængder er til {@code for_persons} ({@code amount × personer / for_persons}), og tilføjede linjer
 *       tæller som andre linjer. Restedage bruger kildedagens version. En del-opskrifts egne "vælg selv"-grupper
 *       tæller som alle valgt. "Fra hvilke retter" er stadig kun rettens navn.</li>
 * </ul>
 */
@Service
public class ShoppingListCalculator {

    /** Flere pakker end det er en tastefejl; linjen får så ingen pakker (packages null), kun mængdeteksten. */
    static final int MAX_PACKAGES = 9_999_999;

    private static final List<Dimension> MEASURED = List.of(Dimension.MASS, Dimension.VOLUME, Dimension.COUNT);
    private static final Map<Dimension, Unit> BASE = Map.of(
            Dimension.MASS, Unit.G, Dimension.VOLUME, Unit.ML, Dimension.COUNT, Unit.STK);

    /**
     * @param weekMeals           ugens dage (plan_meal), i vilkårlig rækkefølge
     * @param unknownDepartmentId afdelingen til ukendte ingredienser (Kolonial)
     * @return linjerne i den rækkefølge, varerne først optræder (dag for dag, ingrediens for ingrediens)
     */
    public List<CalculatedLine> calculate(List<PlanMeal> weekMeals, Integer unknownDepartmentId) {
        return calculate(weekMeals, Map.of(), unknownDepartmentId);
    }

    /**
     * @param weekMeals           ugens dage (plan_meal), i vilkårlig rækkefølge
     * @param components          del-opskrifterne, som retterne bruger, pr. id, med ingredienser og varer hentet
     * @param unknownDepartmentId afdelingen til ukendte ingredienser (Kolonial)
     * @return linjerne i den rækkefølge, varerne først optræder (dag for dag, ingrediens for ingrediens)
     */
    public List<CalculatedLine> calculate(List<PlanMeal> weekMeals, Map<Integer, Recipe> components,
                                          Integer unknownDepartmentId) {
        return calculate(weekMeals, components, Map.of(), unknownDepartmentId);
    }

    /**
     * @param weekMeals           ugens dage (plan_meal), i vilkårlig rækkefølge
     * @param components          del-opskrifterne, som retterne bruger, pr. id, med ingredienser og varer hentet
     * @param adjustments         dagenes tilpasninger (trin 7e) pr. plan_meal-id, med de tilføjede linjers varer og
     *                            afdelinger hentet. En dag uden tilpasning behøver ikke stå her
     * @param unknownDepartmentId afdelingen til ukendte ingredienser (Kolonial)
     * @return linjerne i den rækkefølge, varerne først optræder (dag for dag, ingrediens for ingrediens)
     */
    public List<CalculatedLine> calculate(List<PlanMeal> weekMeals, Map<Integer, Recipe> components,
                                          Map<Integer, List<RecipeAdjustment>> adjustments,
                                          Integer unknownDepartmentId) {
        List<PlanMeal> days = new ArrayList<>(weekMeals);
        days.sort(Comparator.comparingInt(PlanMeal::getDayOfWeek));

        Map<Key, LineSum> lines = new LinkedHashMap<>();
        for (PlanMeal meal : days) {
            Recipe recipe = meal.getRecipe();
            if (recipe == null || meal.isLeftovers()) {
                continue;
            }
            BigDecimal persons = BigDecimal.valueOf(totalPersons(meal, days));
            BigDecimal servings = BigDecimal.valueOf(recipe.getServings());
            DayVersion version = DayIngredientsCalculator.version(recipe,
                    adjustments.getOrDefault(meal.getId(), List.of()));
            for (DayIngredient ingredient : version.counted()) {
                BigDecimal base = BigDecimal.valueOf(ingredient.basePersons());
                Recipe component = ingredient.isComponent() && ingredient.amount() != null
                        ? components.get(ingredient.componentRecipeId()) : null;
                if (component == null) {
                    add(lines, ingredient, persons, base, recipe.getName(), unknownDepartmentId);
                    continue;
                }
                // Gange med antal portioner af del-opskriften; delt med linjens personer (rettens servings, eller
                // for_persons, hvis antallet er rettet i dag). Del-opskriftens linjer tæller alle (også "vælg selv")
                BigDecimal componentPersons = persons.multiply(ingredient.amount());
                for (RecipeIngredient part : component.getIngredients()) {
                    add(lines, DayIngredient.of(part, recipe.getServings()), componentPersons, base,
                            recipe.getName(), unknownDepartmentId);
                }
            }
        }
        return lines.values().stream().map(LineSum::toLine).toList();
    }

    /** Lægger én ingrediens til sin linje (varen eller det ukendte navn). Basisvarer springes over. */
    private static void add(Map<Key, LineSum> lines, DayIngredient ingredient, BigDecimal persons,
                            BigDecimal basePersons, String recipeName, Integer unknownDepartmentId) {
        Item item = ingredient.item();
        if (item != null && item.isStaple()) {
            return;
        }
        LineSum line = item != null
                ? lines.computeIfAbsent(new Key(item.getId(), null),
                        k -> new LineSum(item, null, item.getDepartment().getId()))
                : lines.computeIfAbsent(new Key(null, unknownKey(ingredient)),
                        k -> new LineSum(null, unknownName(ingredient), unknownDepartmentId));
        line.add(ingredient, persons, basePersons);
        line.recipeNames.add(recipeName);
    }

    /** Dagens egne personer plus personerne på de dage, der spiser rester af den. */
    static int totalPersons(PlanMeal source, List<PlanMeal> weekMeals) {
        int total = source.getPersons();
        for (PlanMeal other : weekMeals) {
            if (other != source && other.isLeftoversFrom(source)) {
                total += other.getPersons();
            }
        }
        return total;
    }

    private static String unknownName(DayIngredient ingredient) {
        // Mellemrum inde i navnet samles til ét, så "fiske  sauce" og "fiske sauce" bliver én linje
        String name = ingredient.name() == null ? "" : ingredient.name().strip().replaceAll("\\s+", " ");
        return name.isEmpty() ? ingredient.rawText().strip().replaceAll("\\s+", " ") : name;
    }

    private static String unknownKey(DayIngredient ingredient) {
        return TextKey.of(unknownName(ingredient));
    }

    static BigDecimal round(BigDecimal value) {
        return value.setScale(3, RoundingMode.HALF_UP);
    }

    /** "0,75", "500", "1,5": dansk decimaltegn og ingen overflødige nuller. */
    static String format(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped.toPlainString().replace('.', ',');
    }

    /** En vare (itemId) eller en ukendt ingrediens (navnet med små bogstaver). */
    private record Key(Integer itemId, String text) {
    }

    /** En mængde med et ord, der ikke kan omregnes: "3 fed" eller "2 dåse". Ordet vises, som det først blev skrevet. */
    private static final class WordPart {
        private final String word;
        private BigDecimal sum = BigDecimal.ZERO;

        private WordPart(String word) {
            this.word = word;
        }
    }

    /** Summen for én linje, mens ugens ingredienser lægges sammen. */
    private static final class LineSum {
        private final Item item;
        private final String text;
        private final Integer departmentId;
        // Summer i basisenhed pr. dimension (g, ml, stk)
        private final Map<Dimension, BigDecimal> sums = new EnumMap<>(Dimension.class);
        // Enheden, summen vises i: den skrevne, hvis alle dele har samme enhed ("2 dl"), ellers basisenheden
        private final Map<Dimension, Unit> shownUnits = new EnumMap<>(Dimension.class);
        // PK-mængder pr. pakkeord ("dåse", "bundt"; uden ord "pk")
        private final Map<String, WordPart> packageParts = new LinkedHashMap<>();
        // Mængder med et ord som "fed" eller "skiver" uden enhed
        private final Map<String, WordPart> wordParts = new LinkedHashMap<>();
        // Mindst én ingrediens uden mængde ("salt", "kogte ris")
        private boolean withoutAmount;
        private final Set<String> recipeNames = new LinkedHashSet<>();

        private LineSum(Item item, String text, Integer departmentId) {
            this.item = item;
            this.text = text;
            this.departmentId = departmentId;
        }

        private void add(DayIngredient ingredient, BigDecimal persons, BigDecimal basePersons) {
            if (ingredient.amount() == null) {
                withoutAmount = true;
                return;
            }
            BigDecimal scaled = ingredient.amount().multiply(persons).divide(basePersons, MathContext.DECIMAL64);
            Unit unit = ingredient.unit();
            String word = ingredient.unitLabel() == null ? null : ingredient.unitLabel().strip();
            if (word != null && word.isEmpty()) {
                word = null;
            }
            if (unit == Unit.PK) {
                addWord(packageParts, word == null ? "pk" : word, scaled);
            } else if (unit == null && word != null) {
                addWord(wordParts, word, scaled);
            } else {
                // En mængde uden enhed og uden ord er et antal (som parseren giver STK)
                Unit measured = unit == null ? Unit.STK : unit;
                Dimension dimension = measured.dimension();
                sums.merge(dimension, scaled.multiply(measured.factor()), BigDecimal::add);
                shownUnits.merge(dimension, measured, (a, b) -> a == b ? a : BASE.get(dimension));
            }
        }

        private static void addWord(Map<String, WordPart> parts, String word, BigDecimal amount) {
            WordPart part = parts.computeIfAbsent(word.toLowerCase(Locale.ROOT), k -> new WordPart(word));
            part.sum = part.sum.add(amount);
        }

        private CalculatedLine toLine() {
            List<String> texts = new ArrayList<>();
            BigDecimal neededAmount = null;
            Unit neededUnit = null;
            for (Dimension dimension : MEASURED) {
                BigDecimal sum = sums.get(dimension);
                if (sum != null) {
                    Unit base = BASE.get(dimension);
                    Unit shown = shownUnits.get(dimension);
                    texts.add(format(round(base.convert(round(sum), shown))) + " " + unitText(shown));
                    neededAmount = round(sum);
                    neededUnit = base;
                }
            }
            BigDecimal packageSum = BigDecimal.ZERO;
            for (WordPart part : packageParts.values()) {
                texts.add(format(round(part.sum)) + " " + part.word);
                packageSum = packageSum.add(part.sum);
            }
            if (!packageParts.isEmpty()) {
                neededAmount = round(packageSum);
                neededUnit = Unit.PK;
            }
            for (WordPart part : wordParts.values()) {
                texts.add(format(round(part.sum)) + " " + part.word);
            }
            // Mængden er kun én størrelse, når der er præcis én slags (én dimension eller kun pakker) og intet ord
            int kinds = sums.size() + (packageParts.isEmpty() ? 0 : 1) + wordParts.size();
            if (kinds != 1 || !wordParts.isEmpty()) {
                neededAmount = null;
                neededUnit = null;
            }
            return new CalculatedLine(item == null ? null : item.getId(), text, departmentId, neededAmount,
                    neededUnit, packages(packageSum), texts.isEmpty() ? null : String.join(" + ", texts),
                    List.copyOf(recipeNames));
        }

        /**
         * Null uden pakkestørrelse; ellers pakker fra summen i varens enhed plus PK, og mindst 1 for resten. Null
         * også, hvis antallet er over {@link #MAX_PACKAGES} (en tastefejl som en pakkestørrelse på 0,001 kg): så
         * bærer mængdeteksten linjen, ligesom når en mængde ikke passer i databasen (ShoppingListMerger).
         */
        private Integer packages(BigDecimal packageSum) {
            if (item == null || item.getPackageSize() == null) {
                return null;
            }
            Dimension itemDimension = item.getUnit().dimension();
            BigDecimal packages = BigDecimal.ZERO;
            BigDecimal sum = sums.get(itemDimension);
            if (sum != null) {
                BigDecimal packageInBase = item.getPackageSize().multiply(item.getUnit().factor());
                packages = packages.add(round(sum).divide(packageInBase, 0, RoundingMode.CEILING));
            }
            packages = packages.add(round(packageSum).setScale(0, RoundingMode.CEILING));
            if (packages.compareTo(BigDecimal.valueOf(MAX_PACKAGES)) > 0) {
                return null;
            }
            boolean notConverted = withoutAmount || !wordParts.isEmpty()
                    || sums.keySet().stream().anyMatch(d -> d != itemDimension);
            return notConverted ? Math.max(packages.intValueExact(), 1) : packages.intValueExact();
        }

        private static String unitText(Unit unit) {
            return unit.name().toLowerCase(Locale.ROOT);
        }
    }
}
