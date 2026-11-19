package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.AdjustmentKind;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.Unit;

import java.math.BigDecimal;

import static dk.rrhub.madplan.dto.Decimals.plain;

/**
 * En gemt ændring i dagens tilpasning (trin 7e), som den er gemt: mængden er til {@code forPersons} personer og ikke
 * skaleret.
 *
 * @param group      gruppen, linjen stod i (CHOOSE, REMOVE, CHANGE), ellers null
 * @param name       linjens navn; ved ADD det tolkede navn
 * @param text       ADD: linjen som skrevet ("1 dåse majs"), ellers null
 * @param itemId     ADD: varen, eller null for en ukendt vare
 * @param unit       CHANGE: linjens enhed, da den blev rettet; ADD: den tolkede enhed
 * @param stale      passer ikke længere til opskriften ("findes ikke længere"): linjen findes ikke, har fået en anden
 *                   enhed, eller gruppen er ikke længere "vælg selv". Ignoreres, og sendes ikke med ved næste gem
 */
public record AdjustmentResponse(AdjustmentKind kind, String group, String name, String text, Integer itemId,
                                 BigDecimal amountMin, BigDecimal amount, Unit unit, String unitLabel, String note,
                                 Integer forPersons, boolean stale) {

    public static AdjustmentResponse of(RecipeAdjustment a, boolean stale) {
        return new AdjustmentResponse(a.getKind(), a.getGroupName(), a.getName(), a.getRawText(),
                a.getItem() == null ? null : a.getItem().getId(), plain(a.getAmountMin()), plain(a.getAmount()),
                a.getUnit(), a.getUnitLabel(), a.getNote(), a.getForPersons(), stale);
    }
}
