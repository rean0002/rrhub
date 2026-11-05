package dk.rrhub.madplan;

import dk.rrhub.core.CurrentHousehold;
import dk.rrhub.core.Department;
import dk.rrhub.core.DepartmentRepository;
import dk.rrhub.core.HouseholdRepository;
import dk.rrhub.core.web.ConflictException;
import dk.rrhub.core.web.InvalidInputException;
import dk.rrhub.core.web.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Varekataloget: opret, ret, slet og søg i husstandens varer og deres aliasser.
 * Alle opslag filtreres på det indloggede medlems husstand, så et fremmed id giver 404.
 */
@Service
public class ItemService {

    /** Det, en vare består af (navn og pakkeord er allerede trimmet, se ItemController.ItemRequest). */
    public record ItemData(String name, Integer departmentId, Unit unit, BigDecimal packageSize,
                           String packageLabel, boolean staple) {
    }

    private static final Collator DANISH = Collator.getInstance(Locale.of("da", "DK"));

    private final ItemRepository items;
    private final ItemAliasRepository aliases;
    private final DepartmentRepository departments;
    private final HouseholdRepository households;
    private final CurrentHousehold currentHousehold;

    public ItemService(ItemRepository items, ItemAliasRepository aliases, DepartmentRepository departments,
                       HouseholdRepository households, CurrentHousehold currentHousehold) {
        this.items = items;
        this.aliases = aliases;
        this.departments = departments;
        this.households = households;
        this.currentHousehold = currentHousehold;
    }

    /** Varer sorteret efter afdelingens rækkefølge og derefter navn (dansk alfabet: æ, ø, å til sidst). */
    @Transactional(readOnly = true)
    public List<Item> search(String query) {
        List<Item> result = new ArrayList<>(items.search(currentHousehold.householdId(), likePattern(query)));
        result.sort(Comparator.<Item>comparingInt(i -> i.getDepartment().getSortOrder())
                .thenComparing(i -> i.getDepartment().getId())
                .thenComparing(Item::getName, DANISH));
        return result;
    }

    /** Varen med aliasser. Aliasserne hentes inden transaktionen slutter. */
    @Transactional(readOnly = true)
    public Item get(Integer id) {
        Item item = find(id);
        item.getAliases().size();
        item.getDepartment().getName();
        return item;
    }

    @Transactional
    public Item create(ItemData data) {
        Integer householdId = currentHousehold.householdId();
        if (items.existsByName(householdId, data.name())) {
            throw duplicateName(data.name());
        }
        rejectIfAliasOfAnotherItem(householdId, data.name(), null);
        Item item = new Item(households.getReferenceById(householdId), data.name(), department(data.departmentId()),
                data.unit(), data.packageSize(), data.packageLabel(), data.staple());
        saveAndFlush(item, data.name());
        return item;
    }

    @Transactional
    public Item update(Integer id, ItemData data) {
        Item item = find(id);
        if (items.existsByNameExcept(item.getHousehold().getId(), data.name(), id)) {
            throw duplicateName(data.name());
        }
        rejectIfAliasOfAnotherItem(item.getHousehold().getId(), data.name(), id);
        item.update(data.name(), department(data.departmentId()), data.unit(), data.packageSize(),
                data.packageLabel(), data.staple());
        saveAndFlush(item, data.name());
        item.getAliases().size();
        return item;
    }

    /**
     * Sletter varen og dens aliasser. Når opskrifter og indkøbslister kommer (trin 5 og 9), forhindrer
     * deres fremmednøgler (RESTRICT) sletning af en vare, der bruges, og det bliver her til 409.
     */
    @Transactional
    public void delete(Integer id) {
        Item item = find(id);
        try {
            items.delete(item);
            items.flush();
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(null, "Varen bruges og kan ikke slettes.");
        }
    }

    @Transactional
    public ItemAlias addAlias(Integer itemId, String alias) {
        Item item = find(itemId);
        items.findByName(item.getHousehold().getId(), alias).ifPresent(named -> {
            if (named.getId().equals(item.getId())) {
                throw new ConflictException("alias", "»" + alias + "« er allerede varens navn.");
            }
            throw new ConflictException("alias", "»" + alias + "« er allerede navnet på varen " + named.getName()
                    + ". Omdøb eller slet den vare først, hvis ordet skal betyde " + item.getName() + ".");
        });
        if (aliases.existsByAlias(item.getHousehold().getId(), alias)) {
            throw new ConflictException("alias", "Navnet »" + alias + "« bruges allerede som alias.");
        }
        ItemAlias created = item.addAlias(alias);
        try {
            // Gemmes direkte (persist), så det returnerede alias får sit id. save(item) ville lave merge og en kopi.
            aliases.saveAndFlush(created);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("alias", "Navnet »" + alias + "« bruges allerede som alias.");
        }
        return created;
    }

    @Transactional
    public void deleteAlias(Integer itemId, Integer aliasId) {
        Item item = find(itemId);
        ItemAlias alias = item.getAliases().stream()
                .filter(a -> a.getId().equals(aliasId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Aliasset findes ikke."));
        item.removeAlias(alias);
    }

    /**
     * Et ord må kun pege på én vare: en vares navn må ikke være alias for en anden vare
     * (ellers ville "pasta" i en opskrift kunne betyde to forskellige varer). Et alias på varen selv er ok.
     */
    private void rejectIfAliasOfAnotherItem(Integer householdId, String name, Integer itemId) {
        aliases.findByAlias(householdId, name).ifPresent(alias -> {
            if (!alias.getItem().getId().equals(itemId)) {
                throw new ConflictException("name", "»" + name + "« er allerede et andet navn for "
                        + alias.getItem().getName() + ".");
            }
        });
    }

    private Item find(Integer id) {
        return items.findByIdAndHouseholdId(id, currentHousehold.householdId())
                .orElseThrow(() -> new NotFoundException("Varen findes ikke."));
    }

    private Department department(Integer departmentId) {
        return departments.findByIdAndHouseholdId(departmentId, currentHousehold.householdId())
                .orElseThrow(() -> new InvalidInputException("departmentId", "Vælg en afdeling."));
    }

    // Databasens unikke indeks er sidste værn, hvis to opretter samme navn på samme tid
    private void saveAndFlush(Item item, String name) {
        try {
            items.saveAndFlush(item);
        } catch (DataIntegrityViolationException e) {
            throw duplicateName(name);
        }
    }

    private static ConflictException duplicateName(String name) {
        return new ConflictException("name", "Der findes allerede en vare, der hedder »" + name + "«.");
    }

    /** "Tomat" -> "%tomat%". % og _ i søgningen betyder bogstaveligt % og _. */
    static String likePattern(String query) {
        String q = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        String escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + escaped + "%";
    }
}
