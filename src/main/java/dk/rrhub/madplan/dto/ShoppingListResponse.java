package dk.rrhub.madplan.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * {@code GET /api/weeks/{weekStart}/shopping-list}: ugens liste grupperet pr. afdeling i husstandens rækkefølge.
 *
 * @param revision    listens revision. Sendes som {@code ?sinceRevision=} ved næste polling; er den uændret, svarer
 *                    serveren 204. En uge uden liste har revision 0
 * @param departments kun afdelinger med linjer, i butikkens rækkefølge. Tom liste, hvis listen er tom
 */
public record ShoppingListResponse(LocalDate weekStart, long revision,
                                   List<ShoppingListDepartmentResponse> departments) {
}
