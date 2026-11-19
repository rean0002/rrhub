package dk.rrhub.madplan.model;

import java.util.List;
import java.util.Set;

/**
 * Dagens version af en ret (trin 7e): opskriftens linjer med dagens tilpasning lagt på, og tilføjede linjer til sidst.
 * Laves af DayIngredientsCalculator.
 *
 * @param lines       alle opskriftens linjer i rækkefølge (også fjernede og ikke valgte, med markering), derefter de
 *                    tilføjede. {@link #counted()} er dem, der tæller
 * @param adjustments dagens gemte tilpasninger i rækkefølge
 * @param stale       de tilpasninger blandt {@code adjustments}, der ikke passer længere ("findes ikke længere"):
 *                    linjen findes ikke, har fået en anden enhed eller er ikke længere i en "vælg selv"-gruppe.
 *                    De ignoreres
 * @param needsChoice retten har en "vælg selv"-gruppe, hvor intet er valgt i dag
 */
public record DayVersion(List<DayIngredient> lines, List<RecipeAdjustment> adjustments, Set<RecipeAdjustment> stale,
                         boolean needsChoice) {

    /** De linjer, der tæller i dag: ikke fjernet, og valgt, hvis de står i en "vælg selv"-gruppe. */
    public List<DayIngredient> counted() {
        return lines.stream().filter(DayIngredient::counts).toList();
    }

    /** Dagen har en gemt tilpasning (også en, der ikke passer længere). */
    public boolean adjusted() {
        return !adjustments.isEmpty();
    }

    public boolean isStale(RecipeAdjustment adjustment) {
        return stale.contains(adjustment);
    }
}
