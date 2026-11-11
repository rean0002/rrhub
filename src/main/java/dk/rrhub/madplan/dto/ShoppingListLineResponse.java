package dk.rrhub.madplan.dto;

import dk.rrhub.madplan.model.LineSource;
import dk.rrhub.madplan.model.LineStatus;
import dk.rrhub.madplan.model.ShoppingListLine;

/**
 * En linje på indkøbslisten.
 *
 * @param itemId       varen, null for fri tekst (ukendt ingrediens eller manuel linje uden vare)
 * @param name         linjens tekst, ellers varens navn
 * @param amountText   mængden til visning ("800 g", "3 fed", "500 g + 2 stk"); null uden mængde
 * @param packages     antal pakker; null, når varen ikke har en pakkestørrelse (og for fri tekst og manuelle linjer)
 * @param packageLabel varens pakkeord ("bakke", "dåse") fra kataloget, kun når der er pakker; null betyder, at
 *                     klienten selv vælger et ord (fx "pk")
 * @param recipeNames  retterne, linjen kommer fra, adskilt af ", " (afkortet med ", …"); null på manuelle linjer
 * @param needsRecheck "ændret": linjen var krydset af, men planen skal nu bruge mere, så den er OPEN igen
 * @param updatedBy    initialerne på den, der sidst krydsede af ("Købt af B"); null, hvis ingen har
 */
public record ShoppingListLineResponse(Integer id, LineSource source, Integer itemId, String name, String amountText,
                                       Integer packages, String packageLabel, String recipeNames, LineStatus status,
                                       boolean needsRecheck, String updatedBy) {

    public static ShoppingListLineResponse of(ShoppingListLine line) {
        Integer itemId = line.getItem() == null ? null : line.getItem().getId();
        String packageLabel = line.getItem() != null && line.getPackages() != null
                ? line.getItem().getPackageLabel() : null;
        return new ShoppingListLineResponse(line.getId(), line.getSource(), itemId, line.displayName(),
                line.getAmountText(), line.getPackages(), packageLabel, line.getRecipeNames(), line.getStatus(),
                line.isNeedsRecheck(), line.getUpdatedBy() == null ? null : line.getUpdatedBy().getInitials());
    }
}
