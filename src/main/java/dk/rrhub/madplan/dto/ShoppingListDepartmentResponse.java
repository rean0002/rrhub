package dk.rrhub.madplan.dto;

import java.util.List;

/**
 * En afdeling på indkøbslisten med dens linjer, sorteret efter navn.
 *
 * @param id afdelingens id; null kun, hvis husstanden ikke har en Kolonial-afdeling til linjer uden afdeling
 */
public record ShoppingListDepartmentResponse(Integer id, String name, List<ShoppingListLineResponse> lines) {
}
