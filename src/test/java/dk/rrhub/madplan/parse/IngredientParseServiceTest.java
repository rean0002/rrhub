package dk.rrhub.madplan.parse;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.repository.ItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Kataloget hentes én gang pr. parse og kun for den indloggede husstand. Alle data er opdigtede. */
class IngredientParseServiceTest {

    private static final int HOUSEHOLD = 7;

    private final ItemRepository items = mock(ItemRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final IngredientParseService service = new IngredientParseService(items, current);

    private static Item item(Household household, Department department, int id, String name, boolean staple) {
        Item item = new Item(household, name, department, Unit.G, null, null, staple);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    @Test
    void matcherNavneOgAliasserIHusstandensKatalog() {
        Household household = new Household("Testhusstand");
        Department department = new Department(household, "Kolonial", (short) 5);
        Item soy = item(household, department, 10, "Sojasauce", false);
        ReflectionTestUtils.setField(soy.addAlias("soya"), "id", 90);
        Item water = item(household, department, 11, "Vand", true);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        when(items.findAllWithAliases(HOUSEHOLD)).thenReturn(List.of(soy, water));

        List<ParsedIngredient> result = service.parse("1 dl soya\nVand til at dække\n2 spsk ukendt krydderi");

        assertEquals(3, result.size());
        assertEquals(10, result.get(0).itemId());
        assertEquals("Sojasauce", result.get(0).itemName());
        assertEquals(90, result.get(0).matchedAliasId()); // fundet via aliasset
        assertEquals("soya", result.get(0).matchedAlias());
        assertNull(result.get(1).matchedAliasId()); // varens eget navn
        assertEquals(11, result.get(1).itemId());
        assertTrue(result.get(1).isStaple());
        assertEquals("til at dække", result.get(1).note());
        assertNull(result.get(2).itemId());
        verify(items, times(1)).findAllWithAliases(HOUSEHOLD);
    }

    @Test
    void forLangtInputGiver400UdenDatabaseopslag() {
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.parse("x".repeat(IngredientParser.MAX_CHARS + 1)));
        assertEquals("ingredientsText", e.field());
        verify(items, never()).findAllWithAliases(any());
    }
}
