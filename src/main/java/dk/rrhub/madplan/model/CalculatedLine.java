package dk.rrhub.madplan.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Én beregnet linje på indkøbslisten (trin 8), før den flettes ind i shopping_list_line (trin 9).
 * Laves af {@link dk.rrhub.madplan.service.ShoppingListCalculator}.
 *
 * Linjen er enten en vare ({@code itemId}, {@code text} null) eller en ukendt ingrediens som fri tekst
 * ({@code itemId} null, {@code text} er navnet som skrevet første gang).
 *
 * @param departmentId varens afdeling; ukendte ingredienser ligger under Kolonial
 * @param neededAmount summen i basisenhed (g, ml, stk) eller antal pakker (PK), rundet til 3 decimaler. Kun sat,
 *                     når linjens mængde er én størrelse; ved "500 g + 2 stk" er den null, og teksten bærer det hele
 * @param neededUnit   G, ML, STK eller PK sammen med {@code neededAmount}, ellers null
 * @param packages     antal pakker; null, når varen ikke har en pakkestørrelse (og altid for ukendte ingredienser)
 * @param amountText   mængden til visning, fx "800 g", "3 fed" eller "500 g + 2 stk"; null uden nogen mængde
 * @param recipeNames  de retter, linjen kommer fra, uden gentagelser, i ugens rækkefølge
 */
public record CalculatedLine(Integer itemId, String text, Integer departmentId, BigDecimal neededAmount,
                             Unit neededUnit, Integer packages, String amountText, List<String> recipeNames) {
}
