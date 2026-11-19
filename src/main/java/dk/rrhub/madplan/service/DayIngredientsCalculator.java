package dk.rrhub.madplan.service;

import dk.rrhub.madplan.model.AdjustmentKind;
import dk.rrhub.madplan.model.DayIngredient;
import dk.rrhub.madplan.model.DayVersion;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Dagens version af en ret (trin 7e, "Tilpas til i dag" i docs/plan-v1.md). Ren beregning uden database: opskriften
 * med ingredienser og dagens tilpasninger ind, linjerne med markeringer ud. Bruges af indkøbslisten
 * (ShoppingListCalculator), dagens visning og ugens mærker (WeekPlanService).
 *
 * <p>Reglerne, i rækkefølge:
 * <ol>
 *   <li><b>Start</b> fra opskriftens linjer. En tilpasning gælder linjen med samme gruppe og navn efter
 *       {@link dk.rrhub.madplan.model.TextKey} og samme nummer blandt linjerne med den gruppe og det navn
 *       ({@code occurrence}). Står "hvidløg" to gange i gruppen, rammer en tilpasning altså kun den ene, og findes den
 *       linje ikke længere, passer tilpasningen ikke. Tilpasninger til en anden ret end dagens ignoreres.</li>
 *   <li><b>CHOOSE:</b> i en "vælg selv"-gruppe tæller kun de valgte linjer. Er intet valgt, tæller intet fra gruppen,
 *       og {@code needsChoice} er sand. En del-opskrifts egne "vælg selv"-grupper tæller som alle valgt (de foldes ud
 *       af ShoppingListCalculator og rører ikke denne beregning). CHOOSE på en linje, der ikke længere står i en
 *       "vælg selv"-gruppe, passer ikke længere.</li>
 *   <li><b>REMOVE:</b> linjen tæller ikke. Den står stadig i {@link DayVersion#lines()} med {@code removed}.</li>
 *   <li><b>CHANGE:</b> mængden erstattes, men kun hvis linjen stadig har en mængde og samme enhed og samme ord
 *       ({@code unit} og {@code unit_label}). Ellers ignoreres rettelsen og passer ikke længere. Den nye mængde er til
 *       {@code for_persons} personer ({@link DayIngredient#basePersons()}).</li>
 *   <li><b>ADD:</b> tilføjede linjer kommer til sidst i den rækkefølge, de blev gemt.</li>
 * </ol>
 * En tilpasning, der ikke passer længere ({@link DayVersion#stale()}), ændrer ingenting og vises som "findes ikke
 * længere". Restedage har ingen egen version: de bruger kildedagens (kalderen sender kildedagens ret og tilpasninger).
 */
public final class DayIngredientsCalculator {

    private DayIngredientsCalculator() {
    }

    /**
     * @param recipe      dagens ret med ingredienser
     * @param adjustments dagens tilpasninger i vilkårlig rækkefølge (evt. ingen)
     */
    public static DayVersion version(Recipe recipe, Collection<RecipeAdjustment> adjustments) {
        List<RecipeAdjustment> sorted = new ArrayList<>(adjustments);
        sorted.sort(Comparator.comparingInt(RecipeAdjustment::getPosition));
        List<RecipeAdjustment> forRecipe = sorted.stream()
                .filter(a -> Objects.equals(a.getRecipeId(), recipe.getId())).toList();

        Set<RecipeAdjustment> used = new HashSet<>();
        List<DayIngredient> lines = new ArrayList<>();
        // Gruppenøgle -> om noget i gruppen er valgt, for "vælg selv"-grupperne
        Map<String, Boolean> chooseGroups = new LinkedHashMap<>();
        // Gruppe- og navnenøgle -> hvor mange linjer med den nøgle, der er set (occurrence)
        Map<List<String>, Integer> seen = new HashMap<>();
        for (RecipeIngredient ingredient : recipe.getIngredients()) {
            int occurrence = seen.merge(List.of(RecipeAdjustment.groupKeyOf(ingredient.getGroupName()),
                    RecipeAdjustment.nameKeyOf(ingredient.getName())), 1, Integer::sum) - 1;
            DayIngredient line = DayIngredient.of(ingredient, recipe.getServings());
            boolean chosen = false;
            boolean removed = false;
            RecipeAdjustment change = null;
            for (RecipeAdjustment adjustment : forRecipe) {
                if (!adjustment.targets(ingredient, occurrence)) {
                    continue;
                }
                switch (adjustment.getKind()) {
                    case CHOOSE -> {
                        if (ingredient.isChoosable()) {
                            chosen = true;
                            used.add(adjustment);
                        }
                    }
                    case REMOVE -> {
                        removed = true;
                        used.add(adjustment);
                    }
                    case CHANGE -> {
                        if (change == null && fits(adjustment, ingredient)) {
                            change = adjustment;
                            used.add(adjustment);
                        }
                    }
                    case ADD -> {
                        // ADD peger aldrig på en linje (targets er false)
                    }
                }
            }
            if (ingredient.isChoosable()) {
                chooseGroups.merge(RecipeAdjustment.groupKeyOf(ingredient.getGroupName()), chosen, Boolean::logicalOr);
            }
            lines.add(change == null
                    ? new DayIngredient(ingredient, null, line.group(), line.name(), line.rawText(), line.item(),
                    line.amountMin(), line.amount(), line.unit(), line.unitLabel(), line.note(), line.basePersons(),
                    line.componentRecipeId(), line.choosable(), chosen, removed)
                    : new DayIngredient(ingredient, change, line.group(), line.name(), line.rawText(), line.item(),
                    change.getAmountMin(), change.getAmount(), line.unit(), line.unitLabel(), line.note(),
                    change.getForPersons(), line.componentRecipeId(), line.choosable(), chosen, removed));
        }
        for (RecipeAdjustment adjustment : forRecipe) {
            if (adjustment.getKind() == AdjustmentKind.ADD) {
                used.add(adjustment);
                lines.add(new DayIngredient(null, adjustment, null, adjustment.getName(), adjustment.getRawText(),
                        adjustment.getItem(), adjustment.getAmountMin(), adjustment.getAmount(),
                        adjustment.getUnit(), adjustment.getUnitLabel(), adjustment.getNote(),
                        adjustment.getForPersons(), null, false, false, false));
            }
        }
        Set<RecipeAdjustment> stale = new LinkedHashSet<>();
        for (RecipeAdjustment adjustment : sorted) {
            if (!used.contains(adjustment)) {
                stale.add(adjustment);
            }
        }
        boolean needsChoice = chooseGroups.containsValue(false);
        return new DayVersion(List.copyOf(lines), List.copyOf(sorted), stale, needsChoice);
    }

    /** Retten har en "vælg selv"-gruppe, hvor ingen af tilpasningerne vælger noget. */
    public static boolean needsChoice(Recipe recipe, Collection<RecipeAdjustment> adjustments) {
        return version(recipe, adjustments).needsChoice();
    }

    /** En rettelse passer, når linjen stadig har en mængde og samme enhed og ord som, da den blev rettet. */
    static boolean fits(RecipeAdjustment change, RecipeIngredient ingredient) {
        return ingredient.getAmount() != null && change.getUnit() == ingredient.getUnit()
                && word(change.getUnitLabel()).equals(word(ingredient.getUnitLabel()));
    }

    private static String word(String unitLabel) {
        return unitLabel == null ? "" : unitLabel.strip().toLowerCase(Locale.ROOT);
    }
}
