package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.repository.DepartmentRepository;
import dk.rrhub.core.repository.HouseholdRepository;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.ItemData;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.ItemAlias;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.repository.ItemAliasRepository;
import dk.rrhub.madplan.repository.ItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Forretningsreglerne i varekataloget, uden database. Alle data er opdigtede. */
class ItemServiceTest {

    private static final int HOUSEHOLD = 1;

    private final ItemRepository items = mock(ItemRepository.class);
    private final ItemAliasRepository aliases = mock(ItemAliasRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final HouseholdRepository households = mock(HouseholdRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final ItemService service = new ItemService(items, aliases, departments, households, current);

    private Household household;
    private Department kolonial;
    private Department frost;

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"), HOUSEHOLD);
        kolonial = withId(new Department(household, "Kolonial", (short) 5), 50);
        frost = withId(new Department(household, "Frost", (short) 6), 60);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        when(households.getReferenceById(HOUSEHOLD)).thenReturn(household);
        when(departments.findByIdAndHouseholdId(50, HOUSEHOLD)).thenReturn(Optional.of(kolonial));
        when(departments.findByIdAndHouseholdId(60, HOUSEHOLD)).thenReturn(Optional.of(frost));
        when(departments.findByIdAndHouseholdId(999, HOUSEHOLD)).thenReturn(Optional.empty());
    }

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private static ItemData data(String name, int departmentId) {
        return new ItemData(name, departmentId, Unit.G, new BigDecimal("500"), "pose", false);
    }

    private Item item(int id, String name, Department department) {
        return withId(new Item(household, name, department, Unit.G, null, null, false), id);
    }

    @Test
    void opretterVareIHusstanden() {
        Item created = service.create(data("Pasta", 50));
        assertEquals("Pasta", created.getName());
        assertSame(kolonial, created.getDepartment());
        assertSame(household, created.getHousehold());
        verify(items).saveAndFlush(created);
    }

    @Test
    void dubletNavnGiver409() {
        when(items.existsByName(HOUSEHOLD, "pasta")).thenReturn(true);
        ConflictException e = assertThrows(ConflictException.class, () -> service.create(data("pasta", 50)));
        assertEquals("name", e.field());
        verify(items, never()).saveAndFlush(any());
    }

    @Test
    void samtidigDubletFangesAfDatabasen() {
        when(items.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("unik"));
        assertThrows(ConflictException.class, () -> service.create(data("Pasta", 50)));
    }

    @Test
    void afdelingFraAndenHusstandGiver400() {
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.create(data("Pasta", 999)));
        assertEquals("departmentId", e.field());
    }

    @Test
    void retterVare() {
        Item pasta = item(7, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        service.update(7, new ItemData("Pasta fuldkorn", 60, Unit.KG, BigDecimal.ONE, null, true));
        assertEquals("Pasta fuldkorn", pasta.getName());
        assertSame(frost, pasta.getDepartment());
        assertEquals(Unit.KG, pasta.getUnit());
        assertTrue(pasta.isStaple());
    }

    @Test
    void retMedEgetNavnErOkMenAndenVaresNavnGiver409() {
        Item pasta = item(7, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        when(items.existsByNameExcept(HOUSEHOLD, "Ris", 7)).thenReturn(true);
        service.update(7, data("PASTA", 50));
        assertThrows(ConflictException.class, () -> service.update(7, data("Ris", 50)));
    }

    @Test
    void fremmedVareGiver404() {
        when(items.findByIdAndHouseholdId(8, HOUSEHOLD)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.get(8));
        assertThrows(NotFoundException.class, () -> service.update(8, data("Pasta", 50)));
        assertThrows(NotFoundException.class, () -> service.delete(8));
        assertThrows(NotFoundException.class, () -> service.addAlias(8, "nudler"));
        assertThrows(NotFoundException.class, () -> service.deleteAlias(8, 1));
    }

    @Test
    void varerDerBrugesGiver409VedSletning() {
        Item pasta = item(7, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        doThrow(new DataIntegrityViolationException("fk")).when(items).flush();
        assertThrows(ConflictException.class, () -> service.delete(7));
    }

    @Test
    void aliasTilføjesOgDubletGiver409() {
        Item pasta = item(7, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        ItemAlias alias = service.addAlias(7, "spaghetti");
        assertEquals("spaghetti", alias.getAlias());
        assertEquals(List.of(alias), pasta.getAliases());
        verify(aliases).saveAndFlush(alias);

        when(aliases.existsByAlias(HOUSEHOLD, "Spaghetti")).thenReturn(true);
        ConflictException e = assertThrows(ConflictException.class, () -> service.addAlias(7, "Spaghetti"));
        assertEquals("alias", e.field());
    }

    @Test
    void samtidigAliasDubletFangesAfDatabasen() {
        Item pasta = item(7, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        when(aliases.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("unik"));
        assertThrows(ConflictException.class, () -> service.addAlias(7, "spaghetti"));
    }

    @Test
    void aliasSomIkkeHørerTilVarenGiver404() {
        Item pasta = item(7, "Pasta", kolonial);
        ItemAlias alias = withId(pasta.addAlias("spaghetti"), 3);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        assertThrows(NotFoundException.class, () -> service.deleteAlias(7, 4));
        service.deleteAlias(7, 3);
        assertTrue(pasta.getAliases().isEmpty());
        assertEquals("spaghetti", alias.getAlias());
    }

    @Test
    void søgningSortererEfterAfdelingOgDanskAlfabet() {
        Department frugt = withId(new Department(household, "Frugt & grønt", (short) 1), 10);
        when(items.search(HOUSEHOLD, "%%")).thenReturn(List.of(
                item(1, "Ærter", frost), item(2, "Øko-pasta", kolonial), item(3, "Bulgur", kolonial),
                item(4, "Løg", frugt), item(5, "Zucchini-chips", kolonial)));
        List<String> names = service.search(null).stream().map(Item::getName).toList();
        assertEquals(List.of("Løg", "Bulgur", "Zucchini-chips", "Øko-pasta", "Ærter"), names);
    }

    @Test
    void søgemønsterEscaperJokertegn() {
        assertEquals("%%", ItemService.likePattern(null));
        assertEquals("%%", ItemService.likePattern("   "));
        assertEquals("%tomat%", ItemService.likePattern(" Tomat "));
        assertEquals("%50\\%\\_x\\\\%", ItemService.likePattern("50%_x\\"));
    }

    @Test
    void aliasDerErEnAndenVaresNavnGiver409() {
        Item spaghetti = item(7, "Spaghetti", kolonial);
        Item pasta = item(8, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(spaghetti));
        when(items.findByName(HOUSEHOLD, "pasta")).thenReturn(Optional.of(pasta));
        ConflictException e = assertThrows(ConflictException.class, () -> service.addAlias(7, "pasta"));
        assertTrue(e.getMessage().contains("Pasta"));
        verify(aliases, never()).saveAndFlush(any());
    }

    @Test
    void aliasDerErVarensEgetNavnGiver409() {
        Item pasta = item(8, "Pasta", kolonial);
        when(items.findByIdAndHouseholdId(8, HOUSEHOLD)).thenReturn(Optional.of(pasta));
        when(items.findByName(HOUSEHOLD, "PASTA")).thenReturn(Optional.of(pasta));
        assertThrows(ConflictException.class, () -> service.addAlias(8, "PASTA"));
    }

    @Test
    void nyVareMedEtAliasSomNavnGiver409() {
        Item spaghetti = item(7, "Spaghetti", kolonial);
        ItemAlias alias = spaghetti.addAlias("pasta");
        when(aliases.findByAlias(HOUSEHOLD, "Pasta")).thenReturn(Optional.of(alias));
        ConflictException e = assertThrows(ConflictException.class, () -> service.create(data("Pasta", 50)));
        assertTrue(e.getMessage().contains("Spaghetti"));
        verify(items, never()).saveAndFlush(any());
    }

    @Test
    void omdøbTilEtAndenVaresAliasGiver409MenEgetAliasErOk() {
        Item spaghetti = item(7, "Spaghetti", kolonial);
        ItemAlias alias = spaghetti.addAlias("pasta");
        Item ris = item(9, "Ris", kolonial);
        when(items.findByIdAndHouseholdId(7, HOUSEHOLD)).thenReturn(Optional.of(spaghetti));
        when(items.findByIdAndHouseholdId(9, HOUSEHOLD)).thenReturn(Optional.of(ris));
        when(aliases.findByAlias(HOUSEHOLD, "Pasta")).thenReturn(Optional.of(alias));
        assertThrows(ConflictException.class, () -> service.update(9, data("Pasta", 50)));
        assertEquals("Pasta", service.update(7, data("Pasta", 50)).getName());
    }
}
