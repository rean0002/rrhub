package dk.rrhub.madplan.service;

import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.madplan.model.CalculatedLine;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.LineSource;
import dk.rrhub.madplan.model.LineStatus;
import dk.rrhub.madplan.model.ShoppingList;
import dk.rrhub.madplan.model.ShoppingListLine;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.model.WeekPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fletning af en ny beregning ind i listens gemte linjer (plan-v1, regel 1), uden database. Opdigtede data. */
class ShoppingListMergerTest {

    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-11-09T10:00:00+01:00");
    private static final OffsetDateTime T1 = T0.plusHours(1);

    private Household household;
    private ShoppingList list;
    private Department groent;
    private Department kolonial;
    private Item tomater;
    private Item loeg;
    private AppUser b;
    private final Map<Integer, Item> itemsById = new HashMap<>();
    private final Map<Integer, Department> departmentsById = new HashMap<>();
    private final List<ShoppingListLine> lines = new ArrayList<>();
    private int nextId = 100;

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"), 1);
        list = withId(new ShoppingList(withId(new WeekPlan(household, LocalDate.of(2026, 11, 9)), 10)), 20);
        groent = department("Frugt & grønt", 1);
        kolonial = department("Kolonial", 5);
        tomater = item("Hakkede tomater", kolonial, "dåse");
        loeg = item("Løg", groent, null);
        b = withId(new AppUser(household, "user_test2", "B"), 2);
    }

    // ---------- Hjælpere ----------

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private Department department(String name, int id) {
        Department department = withId(new Department(household, name, (short) id), id);
        departmentsById.put(id, department);
        return department;
    }

    private Item item(String name, Department department, String packageLabel) {
        Item item = withId(new Item(household, name, department, Unit.G, new BigDecimal("400"), packageLabel, false),
                nextId++);
        itemsById.put(item.getId(), item);
        return item;
    }

    private static CalculatedLine calc(Item item, String amount, Unit unit, Integer packages, String amountText,
                                       String... recipes) {
        return new CalculatedLine(item.getId(), null, item.getDepartment().getId(),
                amount == null ? null : new BigDecimal(amount), unit, packages, amountText, List.of(recipes));
    }

    private CalculatedLine unknown(String text, String amountText, String... recipes) {
        return new CalculatedLine(null, text, kolonial.getId(), null, null, null, amountText, List.of(recipes));
    }

    private ShoppingListMerger.Result merge(CalculatedLine... calculated) {
        return ShoppingListMerger.merge(list, lines, List.of(calculated), itemsById::get, departmentsById::get, T1);
    }

    /** En gemt, genereret linje som efter en tidligere fletning. */
    private ShoppingListLine stored(CalculatedLine calculated) {
        ShoppingListMerger.Result first = ShoppingListMerger.merge(list, List.of(), List.of(calculated),
                itemsById::get, departmentsById::get, T0);
        ShoppingListLine line = withId(first.added().getFirst(), nextId++);
        lines.add(line);
        return line;
    }

    private ShoppingListLine ticked(CalculatedLine calculated, LineStatus status) {
        ShoppingListLine line = stored(calculated);
        line.changeStatus(status, b, T0);
        return line;
    }

    // ---------- Nye linjer ----------

    @Test
    void nyeVarerBliverNyeGenereredeLinjer() {
        ShoppingListMerger.Result result = merge(
                calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"),
                unknown("Fiskesauce", "2 spsk", "Testsuppe"));
        assertTrue(result.changed());
        assertEquals(2, result.added().size());
        ShoppingListLine line = result.added().getFirst();
        assertEquals(LineSource.GENERATED, line.getSource());
        assertSame(tomater, line.getItem());
        assertNull(line.getText());
        assertSame(kolonial, line.getDepartment());
        assertEquals(0, new BigDecimal("800").compareTo(line.getNeededAmount()));
        assertEquals(Unit.G, line.getNeededUnit());
        assertEquals(2, line.getPackages());
        assertEquals("800 g", line.getAmountText());
        assertEquals("Testgryde", line.getRecipeNames());
        assertEquals(LineStatus.OPEN, line.getStatus());
        assertFalse(line.isNeedsRecheck());
        ShoppingListLine fri = result.added().get(1);
        assertNull(fri.getItem());
        assertEquals("Fiskesauce", fri.getText());
        assertEquals("Fiskesauce", fri.displayName());
    }

    // ---------- Varen findes stadig ----------

    @Test
    void afkrydsningOverleverEnPlanændringMedSammeAntalPakker() {
        ShoppingListLine line = ticked(calc(tomater, "300", Unit.G, 1, "300 g", "Testgryde"), LineStatus.HAVE);
        ShoppingListMerger.Result result = merge(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde", "Testsuppe"));
        assertEquals(1, result.updated());
        assertTrue(result.added().isEmpty());
        assertTrue(result.removed().isEmpty());
        assertEquals(LineStatus.HAVE, line.getStatus());
        assertFalse(line.isNeedsRecheck());
        assertSame(b, line.getUpdatedBy());
        assertEquals("400 g", line.getAmountText());
        assertEquals("Testgryde, Testsuppe", line.getRecipeNames());
    }

    @Test
    void flerePakkerPåEnAfkrydsetLinjeGiverOpenOgÆndret() {
        ShoppingListLine line = ticked(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"), LineStatus.BOUGHT);
        merge(calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"));
        assertEquals(LineStatus.OPEN, line.getStatus());
        assertTrue(line.isNeedsRecheck());
        assertNull(line.getUpdatedBy());
        assertEquals(T1, line.getUpdatedAt());
        assertEquals(2, line.getPackages());
    }

    @Test
    void færrePakkerBeholderAfkrydsningen() {
        ShoppingListLine line = ticked(calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"), LineStatus.BOUGHT);
        merge(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"));
        assertEquals(LineStatus.BOUGHT, line.getStatus());
        assertFalse(line.isNeedsRecheck());
        assertEquals(1, line.getPackages());
    }

    @Test
    void flerePakkerPåEnÅbenLinjeMarkeresIkkeSomÆndret() {
        ShoppingListLine line = stored(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"));
        merge(calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"));
        assertEquals(LineStatus.OPEN, line.getStatus());
        assertFalse(line.isNeedsRecheck());
    }

    @Test
    void udenPakkerSammenlignesMængdenISammeEnhed() {
        ShoppingListLine mere = ticked(calc(loeg, "2", Unit.STK, null, "2 stk", "Testgryde"), LineStatus.HAVE);
        merge(calc(loeg, "3", Unit.STK, null, "3 stk", "Testgryde"));
        assertEquals(LineStatus.OPEN, mere.getStatus());
        assertTrue(mere.isNeedsRecheck());

        lines.clear();
        ShoppingListLine mindre = ticked(calc(loeg, "3", Unit.STK, null, "3 stk", "Testgryde"), LineStatus.HAVE);
        merge(calc(loeg, "1", Unit.STK, null, "1 stk", "Testgryde"));
        assertEquals(LineStatus.HAVE, mindre.getStatus());
        assertFalse(mindre.isNeedsRecheck());
    }

    @Test
    void mængderDerIkkeKanSammenlignesTjekkesIgenNårTekstenÆndres() {
        ShoppingListLine line = ticked(unknown("Hvidløg", "3 fed", "Testgryde"), LineStatus.HAVE);
        merge(unknown("Hvidløg", "3 fed + 1 stk", "Testgryde"));
        assertEquals(LineStatus.OPEN, line.getStatus());
        assertTrue(line.isNeedsRecheck());
    }

    @Test
    void kunNyeRetterÆndrerIkkeAfkrydsningen() {
        ShoppingListLine line = ticked(unknown("Hvidløg", "3 fed", "Testgryde"), LineStatus.BOUGHT);
        ShoppingListMerger.Result result = merge(unknown("Hvidløg", "3 fed", "Testsuppe"));
        assertTrue(result.changed());
        assertEquals(LineStatus.BOUGHT, line.getStatus());
        assertEquals("Testsuppe", line.getRecipeNames());
    }

    @Test
    void ukendtNavnMatchesUdenHensynTilStoreOgSmåBogstaver() {
        ShoppingListLine line = ticked(unknown("fiskesauce", "2 spsk", "Testsuppe"), LineStatus.HAVE);
        ShoppingListMerger.Result result = merge(unknown("Fiskesauce", "2 spsk", "Testsuppe"));
        assertTrue(result.added().isEmpty());
        assertTrue(result.removed().isEmpty());
        assertEquals("Fiskesauce", line.getText());
        assertEquals(LineStatus.HAVE, line.getStatus());
    }

    @Test
    void ukendtNavnFårSammeNøgleSomDatabasensIndeks() {
        ShoppingListLine line = ticked(unknown("ΟΔΟΣ", "1 stk", "Testgryde"), LineStatus.HAVE);
        assertEquals(dk.rrhub.madplan.model.TextKey.of("ΟΔΟΣ"), line.getTextKey());
        // Java ville med toLowerCase se to navne; TextKey ser ét, ligesom det unikke indeks på text_key
        ShoppingListMerger.Result result = merge(unknown("οδοσ", "1 stk", "Testgryde"));
        assertTrue(result.added().isEmpty());
        assertTrue(result.removed().isEmpty());
        assertEquals("οδοσ", line.getText());
        assertEquals(LineStatus.HAVE, line.getStatus());
    }

    @Test
    void kunGenereredeLinjerUdenVareHarEnNøgle() {
        assertNull(stored(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde")).getTextKey());
        assertNull(ShoppingListLine.manual(list, null, "Køkkenrulle", null, T0).getTextKey());
        assertEquals("fiskesauce", stored(unknown("Fiskesauce", null, "Testsuppe")).getTextKey());
    }

    @Test
    void uændretBeregningÆndrerIngenting() {
        ShoppingListLine line = ticked(calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"), LineStatus.HAVE);
        ShoppingListMerger.Result result = merge(calc(tomater, "800.000", Unit.G, 2, "800 g", "Testgryde"));
        assertFalse(result.changed());
        assertEquals(0, result.updated());
        assertEquals(T0, line.getUpdatedAt());
    }

    @Test
    void nyAfdelingIKatalogetFølgerMed() {
        ShoppingListLine line = stored(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"));
        ReflectionTestUtils.setField(tomater, "department", groent);
        assertTrue(merge(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde")).changed());
        assertSame(groent, line.getDepartment());
    }

    // ---------- Varen skal ikke længere bruges ----------

    @Test
    void varenDerIkkeLængereSkalBrugesSlettesOgsåNårDenErKrydsetAf() {
        ShoppingListLine tomatLinje = ticked(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"), LineStatus.BOUGHT);
        ShoppingListLine loegLinje = stored(calc(loeg, "2", Unit.STK, null, "2 stk", "Testgryde"));
        ShoppingListMerger.Result result = merge(calc(loeg, "2", Unit.STK, null, "2 stk", "Testgryde"));
        assertEquals(List.of(tomatLinje), result.removed());
        assertTrue(result.changed());
        assertFalse(result.removed().contains(loegLinje));
    }

    @Test
    void tomPlanSletterAlleGenereredeLinjer() {
        stored(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"));
        stored(unknown("Fiskesauce", "2 spsk", "Testsuppe"));
        assertEquals(2, merge().removed().size());
    }

    // ---------- Manuelle linjer ----------

    @Test
    void manuelleLinjerRøresAldrig() {
        ShoppingListLine manual = withId(ShoppingListLine.manual(list, tomater, null, kolonial, T0), 99);
        manual.changeStatus(LineStatus.BOUGHT, b, T0);
        ShoppingListLine fri = withId(ShoppingListLine.manual(list, null, "Køkkenrulle", null, T0), 98);
        lines.add(manual);
        lines.add(fri);
        // Planen skal også bruge tomater: det giver en ny genereret linje ved siden af den manuelle
        ShoppingListMerger.Result result = merge(calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"));
        assertEquals(1, result.added().size());
        assertTrue(result.removed().isEmpty());
        assertEquals(0, result.updated());
        assertEquals(LineStatus.BOUGHT, manual.getStatus());
        assertNull(manual.getAmountText());
        assertNull(manual.getPackages());

        // Og en tom plan sletter dem heller ikke
        assertTrue(merge().removed().isEmpty());
    }

    // ---------- Kolonnernes længder ----------

    @Test
    void langeTeksterAfkortesTilKolonnerne() {
        String name = "a".repeat(200);
        String amount = "1 fed + ".repeat(20) + "1 fed";
        ShoppingListLine line = merge(unknown(name, amount, "Testgryde")).added().getFirst();
        assertEquals(150, line.getText().length());
        assertTrue(line.getText().endsWith("…"));
        assertEquals(100, line.getAmountText().length());
        assertTrue(line.getAmountText().endsWith("…"));
    }

    @Test
    void retterSamlesMedKommaOgAfkortesVedEtHeltNavn() {
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            names.add("Testret nummer " + i + " med et langt navn");
        }
        String joined = ShoppingListMerger.joinNames(names, 300);
        assertTrue(joined.length() <= 300);
        assertTrue(joined.startsWith("Testret nummer 1 med et langt navn, Testret nummer 2"));
        assertTrue(joined.endsWith(" med et langt navn, …"));
        assertEquals("A, B", ShoppingListMerger.joinNames(List.of("A", "B"), 300));
        assertNull(ShoppingListMerger.joinNames(List.of(), 300));
        // Et enkelt navn, der er for langt, afkortes med "…"
        assertEquals(10, ShoppingListMerger.joinNames(List.of("x".repeat(20)), 10).length());
    }

    @Test
    void emojiDelesIkkeVedAfkortning() {
        String text = "a".repeat(148) + "🍅" + "b";
        ShoppingListLine line = merge(unknown(text, null, "Testgryde")).added().getFirst();
        assertEquals("a".repeat(148) + "…", line.getText());
    }

    @Test
    void enMængdeForStorTilKolonnenGemmesKunSomTekst() {
        ShoppingListLine line = merge(calc(loeg, "12345678.5", Unit.G, null, "12345678,5 g", "Testgryde"))
                .added().getFirst();
        assertNull(line.getNeededAmount());
        assertNull(line.getNeededUnit());
        assertEquals("12345678,5 g", line.getAmountText());
    }

    @Test
    void toUkendteNavneDerErEnsEfterAfkortningLæggesSammen() {
        String prefix = "b".repeat(160);
        ShoppingListMerger.Result result = merge(
                unknown(prefix + "1", "1 stk", "Testgryde"),
                unknown(prefix + "2", "2 dl", "Testsuppe"));
        assertEquals(1, result.added().size());
        ShoppingListLine line = result.added().getFirst();
        assertEquals("1 stk + 2 dl", line.getAmountText());
        assertEquals("Testgryde, Testsuppe", line.getRecipeNames());
    }

    // ---------- Afkrydsning ----------

    @Test
    void afkrydsningFjernerÆndretOgGemmerHvem() {
        ShoppingListLine line = ticked(calc(tomater, "400", Unit.G, 1, "400 g", "Testgryde"), LineStatus.BOUGHT);
        merge(calc(tomater, "800", Unit.G, 2, "800 g", "Testgryde"));
        assertTrue(line.isNeedsRecheck());
        line.changeStatus(LineStatus.BOUGHT, b, T1);
        assertFalse(line.isNeedsRecheck());
        assertSame(b, line.getUpdatedBy());
        assertEquals(LineStatus.BOUGHT, line.getStatus());
    }
}
