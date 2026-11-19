package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.repository.DepartmentRepository;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.ShoppingListDepartmentResponse;
import dk.rrhub.madplan.dto.ShoppingListLineRequest;
import dk.rrhub.madplan.dto.ShoppingListLineResponse;
import dk.rrhub.madplan.dto.ShoppingListResponse;
import dk.rrhub.madplan.model.CalculatedLine;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.LineSource;
import dk.rrhub.madplan.model.LineStatus;
import dk.rrhub.madplan.model.ShoppingList;
import dk.rrhub.madplan.model.ShoppingListLine;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeAdjustmentRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.repository.ShoppingListLineRepository;
import dk.rrhub.madplan.repository.ShoppingListRepository;
import dk.rrhub.madplan.repository.WeekPlanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ShoppingListService uden database: låserækkefølge, revision, husstandstjek og gruppering. Repositories er mocket.
 * Fletningen selv testes i ShoppingListMergerTest, og samtidighed mod en rigtig database i ShoppingListDatabaseTest.
 * Opdigtede data.
 */
class ShoppingListServiceTest {

    private static final int HOUSEHOLD = 1;
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 9);

    private final WeekPlanRepository weeks = mock(WeekPlanRepository.class);
    private final PlanMealRepository meals = mock(PlanMealRepository.class);
    private final ShoppingListRepository lists = mock(ShoppingListRepository.class);
    private final ShoppingListLineRepository lines = mock(ShoppingListLineRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final DepartmentRepository departments = mock(DepartmentRepository.class);
    private final ShoppingListCalculator calculator = mock(ShoppingListCalculator.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final RecipeRepository recipes = mock(RecipeRepository.class);
    private final RecipeAdjustmentRepository adjustments = mock(RecipeAdjustmentRepository.class);
    private final ShoppingListService service = new ShoppingListService(weeks, meals, lists, lines, items,
            departments, calculator, current, recipes, adjustments);

    private Household household;
    private AppUser user;
    private WeekPlan week;
    private ShoppingList list;
    private Department groent;
    private Department kolonial;
    private Item tomater;

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"), HOUSEHOLD);
        user = withId(new AppUser(household, "user_test1", "A"), 1);
        when(current.currentUser()).thenReturn(user);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        week = withId(new WeekPlan(household, MONDAY), 10);
        list = withId(new ShoppingList(week), 20);
        groent = withId(new Department(household, "Frugt & grønt", (short) 1), 1);
        kolonial = withId(new Department(household, "Kolonial", (short) 5), 5);
        tomater = withId(new Item(household, "Hakkede tomater", kolonial, Unit.G, new BigDecimal("400"), "dåse",
                false), 30);
        when(departments.findByHouseholdIdAndName(HOUSEHOLD, "Kolonial")).thenReturn(Optional.of(kolonial));
        when(departments.findByHouseholdIdOrderBySortOrderAscIdAsc(HOUSEHOLD)).thenReturn(List.of(groent, kolonial));
        when(departments.getReferenceById(5)).thenReturn(kolonial);
        when(items.getReferenceById(30)).thenReturn(tomater);
    }

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private void weekExists() {
        when(weeks.findByHouseholdIdAndWeekStart(HOUSEHOLD, MONDAY)).thenReturn(Optional.of(week));
        when(weeks.findForUpdate(HOUSEHOLD, MONDAY)).thenReturn(Optional.of(week));
    }

    private void listExists(ShoppingListLine... stored) {
        when(lists.findByWeekPlanId(10)).thenReturn(Optional.of(list));
        when(lists.findForUpdateByWeekPlanId(10)).thenReturn(Optional.of(list));
        when(lists.findForUpdate(20)).thenReturn(Optional.of(list));
        when(lines.findByListWithItems(20)).thenReturn(new ArrayList<>(List.of(stored)));
    }

    private ShoppingListLine line(int id, ShoppingListLine line) {
        withId(line, id);
        when(lines.findListId(id, HOUSEHOLD)).thenReturn(Optional.of(20));
        when(lines.findInList(id, 20)).thenReturn(Optional.of(line));
        return line;
    }

    private CalculatedLine tomatLinje(int packages) {
        return new CalculatedLine(30, null, 5, new BigDecimal(400 * packages), Unit.G, packages,
                400 * packages + " g", List.of("Testgryde"));
    }

    // ---------- GET ----------

    @Test
    void ugeUdenListeGiverTomListeMedRevision0UdenAtOpretteNoget() {
        when(weeks.findByHouseholdIdAndWeekStart(HOUSEHOLD, MONDAY)).thenReturn(Optional.empty());
        ShoppingListResponse response = service.get(MONDAY, null).orElseThrow();
        assertEquals(MONDAY, response.weekStart());
        assertEquals(0, response.revision());
        assertTrue(response.departments().isEmpty());
        // Og revision 0 er "uændret"
        assertTrue(service.get(MONDAY, 0L).isEmpty());
        verify(weeks, never()).insertIfMissing(anyInt(), any());
        verify(lists, never()).insertIfMissing(anyInt());
    }

    @Test
    void sammeRevisionGiverIngentingOgEnAndenGiverHeleListen() {
        weekExists();
        listExists();
        list.bumpRevision();
        list.bumpRevision();
        assertTrue(service.get(MONDAY, 2L).isEmpty());
        assertEquals(2, service.get(MONDAY, 1L).orElseThrow().revision());
        assertEquals(2, service.get(MONDAY, null).orElseThrow().revision());
    }

    @Test
    void ugeDerIkkeErEnMandagGiver400() {
        LocalDate tuesday = MONDAY.plusDays(1);
        assertEquals("weekStart",
                assertThrows(InvalidInputException.class, () -> service.get(tuesday, null)).field());
        assertEquals("weekStart",
                assertThrows(InvalidInputException.class, () -> service.regenerate(tuesday)).field());
        assertEquals("weekStart", assertThrows(InvalidInputException.class,
                () -> service.addLine(tuesday, new ShoppingListLineRequest("Køkkenrulle", null, null))).field());
    }

    // ---------- Genberegning ----------

    @Test
    void opdaterListeIEnUgeDerIkkeFindesOpretterIngenting() {
        when(weeks.findForUpdate(HOUSEHOLD, MONDAY)).thenReturn(Optional.empty());
        ShoppingListResponse response = service.regenerate(MONDAY);
        assertEquals(0, response.revision());
        verify(lists, never()).insertIfMissing(anyInt());
        verify(calculator, never()).calculate(anyList(), any());
    }

    @Test
    void enPlanUdenVarerOpretterIkkeEnListe() {
        when(calculator.calculate(anyList(), anyMap(), anyMap(), eq(5))).thenReturn(List.of());
        when(lists.findForUpdateByWeekPlanId(10)).thenReturn(Optional.empty());
        assertNull(service.recalculate(week));
        verify(lists, never()).insertIfMissing(anyInt());
        verify(lines, never()).saveAll(anyList());
    }

    @Test
    void genberegningLåserListenFørLinjerneOgTællerRevisionOp() {
        listExists();
        when(calculator.calculate(anyList(), anyMap(), anyMap(), eq(5))).thenReturn(List.of(tomatLinje(1)));
        assertSame(list, service.recalculate(week));
        InOrder order = inOrder(meals, calculator, lists, lines);
        order.verify(meals).findForShoppingList(10);
        order.verify(calculator).calculate(anyList(), anyMap(), anyMap(), eq(5));
        order.verify(lists).insertIfMissing(10);
        order.verify(lists).findForUpdateByWeekPlanId(10);
        order.verify(lines).findByListWithItems(20);
        order.verify(lines).saveAll(anyList());
        assertEquals(1, list.getRevision());
        assertTrue(list.getGeneratedAt() != null);
    }

    @Test
    void genberegningUdenÆndringerTællerIkkeRevisionOp() {
        ShoppingListLine stored = ShoppingListLine.generated(list, tomater, null, kolonial, OffsetDateTime.now());
        stored.refresh(null, kolonial, new BigDecimal("400"), Unit.G, 1, "400 g", "Testgryde", OffsetDateTime.now());
        listExists(withId(stored, 40));
        when(calculator.calculate(anyList(), anyMap(), anyMap(), eq(5))).thenReturn(List.of(tomatLinje(1)));
        service.recalculate(week);
        assertEquals(0, list.getRevision());
    }

    @Test
    void opdaterListeLåserUgenFørListen() {
        weekExists();
        listExists();
        when(calculator.calculate(anyList(), anyMap(), anyMap(), eq(5))).thenReturn(List.of(tomatLinje(2)));
        ShoppingListResponse response = service.regenerate(MONDAY);
        InOrder order = inOrder(weeks, lists);
        order.verify(weeks).findForUpdate(HOUSEHOLD, MONDAY);
        order.verify(lists).findForUpdateByWeekPlanId(10);
        assertEquals(1, response.revision());
    }

    // ---------- Manuelle linjer ----------

    @Test
    void manuelLinjeKræverTekstEllerVare() {
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.addLine(MONDAY, new ShoppingListLineRequest("  ", null, null)));
        assertEquals("text", e.field());
        verify(weeks, never()).insertIfMissing(anyInt(), any());
    }

    @Test
    void manuelLinjeMedFremmedVareEllerAfdelingGiver400UdenAtLåse() {
        when(items.findByIdAndHouseholdId(77, HOUSEHOLD)).thenReturn(Optional.empty());
        when(departments.findByIdAndHouseholdId(88, HOUSEHOLD)).thenReturn(Optional.empty());
        assertEquals("itemId", assertThrows(InvalidInputException.class,
                () -> service.addLine(MONDAY, new ShoppingListLineRequest(null, 77, null))).field());
        assertEquals("departmentId", assertThrows(InvalidInputException.class,
                () -> service.addLine(MONDAY, new ShoppingListLineRequest("Køkkenrulle", null, 88))).field());
        verify(weeks, never()).findForUpdate(anyInt(), any());
    }

    @Test
    void manuelLinjeOpretterUgeOgListeILåserækkefølgeOgTællerOp() {
        weekExists();
        listExists();
        ShoppingListLineResponse response = service.addLine(MONDAY,
                new ShoppingListLineRequest("Køkkenrulle", null, null));
        InOrder order = inOrder(weeks, lists, lines);
        order.verify(weeks).insertIfMissing(HOUSEHOLD, MONDAY);
        order.verify(weeks).findForUpdate(HOUSEHOLD, MONDAY);
        order.verify(lists).insertIfMissing(10);
        order.verify(lists).findForUpdateByWeekPlanId(10);
        order.verify(lines).save(any());
        assertEquals(1, list.getRevision());
        assertEquals(LineSource.MANUAL, response.source());
        assertEquals("Køkkenrulle", response.name());
        assertEquals(LineStatus.OPEN, response.status());
        assertNull(response.recipeNames());
    }

    @Test
    void manuelLinjeFårVarensAfdelingEllersKolonial() {
        weekExists();
        listExists();
        when(items.findByIdAndHouseholdId(30, HOUSEHOLD)).thenReturn(Optional.of(tomater));
        ReflectionTestUtils.setField(tomater, "department", groent);
        service.addLine(MONDAY, new ShoppingListLineRequest(null, 30, null));
        service.addLine(MONDAY, new ShoppingListLineRequest("Køkkenrulle", null, null));
        org.mockito.ArgumentCaptor<ShoppingListLine> saved = org.mockito.ArgumentCaptor.forClass(ShoppingListLine.class);
        verify(lines, org.mockito.Mockito.times(2)).save(saved.capture());
        assertSame(groent, saved.getAllValues().get(0).getDepartment());
        assertEquals("Hakkede tomater", saved.getAllValues().get(0).displayName());
        assertSame(kolonial, saved.getAllValues().get(1).getDepartment());
    }

    // ---------- Afkrydsning og sletning ----------

    @Test
    void afkrydsningGemmerHvemOgTællerRevisionOp() {
        listExists();
        line(40, ShoppingListLine.generated(list, tomater, null, kolonial, OffsetDateTime.now()));
        ShoppingListLineResponse response = service.changeStatus(40, LineStatus.BOUGHT);
        assertEquals(LineStatus.BOUGHT, response.status());
        assertEquals("A", response.updatedBy());
        assertFalse(response.needsRecheck());
        assertEquals(1, list.getRevision());
        InOrder order = inOrder(lines, lists);
        order.verify(lines).findListId(40, HOUSEHOLD);
        order.verify(lists).findForUpdate(20);
        order.verify(lines).findInList(40, 20);
    }

    @Test
    void linjeFraEnAndenHusstandGiver404UdenLås() {
        when(lines.findListId(41, HOUSEHOLD)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.changeStatus(41, LineStatus.HAVE));
        assertThrows(NotFoundException.class, () -> service.deleteLine(41));
        verify(lists, never()).findForUpdate(anyInt());
    }

    @Test
    void linjeSlettetAfEnSamtidigGenberegningGiver404() {
        listExists();
        when(lines.findListId(42, HOUSEHOLD)).thenReturn(Optional.of(20));
        when(lines.findInList(42, 20)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.changeStatus(42, LineStatus.HAVE));
        assertEquals(0, list.getRevision());
    }

    @Test
    void genereretLinjeKanIkkeSlettes() {
        listExists();
        line(40, ShoppingListLine.generated(list, tomater, null, kolonial, OffsetDateTime.now()));
        assertThrows(ConflictException.class, () -> service.deleteLine(40));
        verify(lines, never()).delete(any());
        assertEquals(0, list.getRevision());
    }

    @Test
    void manuelLinjeSlettesOgRevisionTællesOp() {
        listExists();
        ShoppingListLine manual = line(43, ShoppingListLine.manual(list, null, "Køkkenrulle", null,
                OffsetDateTime.now()));
        service.deleteLine(43);
        verify(lines).delete(manual);
        assertEquals(1, list.getRevision());
    }

    // ---------- Gruppering ----------

    @Test
    void linjerGrupperesIAfdelingernesRækkefølgeOgSorteresEfterDanskAlfabet() {
        OffsetDateTime now = OffsetDateTime.now();
        Department frost = withId(new Department(household, "Frost", (short) 6), 6);
        List<ShoppingListLine> found = List.of(
                withId(ShoppingListLine.manual(list, null, "Ål", kolonial, now), 1),
                withId(ShoppingListLine.manual(list, null, "Øl", null, now), 2),
                withId(ShoppingListLine.manual(list, null, "Æbler", groent, now), 3),
                withId(ShoppingListLine.manual(list, null, "Zucchini", groent, now), 4),
                withId(ShoppingListLine.manual(list, null, "Agurk", groent, now), 5),
                withId(ShoppingListLine.manual(list, null, "Is", frost, now), 6));
        // Frost er ikke en af husstandens afdelinger her og lægges derfor også under Kolonial
        List<ShoppingListDepartmentResponse> groups = ShoppingListService.group(List.of(groent, kolonial), found);
        assertEquals(2, groups.size());
        assertEquals("Frugt & grønt", groups.get(0).name());
        assertEquals(List.of("Agurk", "Zucchini", "Æbler"),
                groups.get(0).lines().stream().map(ShoppingListLineResponse::name).toList());
        assertEquals("Kolonial", groups.get(1).name());
        assertEquals(List.of("Is", "Øl", "Ål"),
                groups.get(1).lines().stream().map(ShoppingListLineResponse::name).toList());
    }

    @Test
    void udenKolonialStårLinjerUdenAfdelingSidstUnderAndet() {
        OffsetDateTime now = OffsetDateTime.now();
        List<ShoppingListDepartmentResponse> groups = ShoppingListService.group(List.of(groent), List.of(
                withId(ShoppingListLine.manual(list, null, "Køkkenrulle", null, now), 1),
                withId(ShoppingListLine.manual(list, null, "Agurk", groent, now), 2)));
        assertEquals(2, groups.size());
        assertEquals("Andet", groups.get(1).name());
        assertNull(groups.get(1).id());
    }

    @Test
    void pakkeordKommerFraVarenKunNårDerErPakker() {
        ShoppingListLine line = ShoppingListLine.generated(list, tomater, null, kolonial, OffsetDateTime.now());
        line.refresh(null, kolonial, new BigDecimal("800"), Unit.G, 2, "800 g", "Testgryde", OffsetDateTime.now());
        assertEquals("dåse", ShoppingListLineResponse.of(line).packageLabel());
        line.refresh(null, kolonial, new BigDecimal("800"), Unit.G, null, "800 g", "Testgryde",
                OffsetDateTime.now());
        assertNull(ShoppingListLineResponse.of(line).packageLabel());
    }
}
