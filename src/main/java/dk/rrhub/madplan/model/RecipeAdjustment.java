package dk.rrhub.madplan.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Én ændring i dagens tilpasning af retten (trin 7e). Svarer til tabellen "recipe_adjustment".
 *
 * <p>CHOOSE, REMOVE og CHANGE peger på en ingrediens med gruppe og navn ({@link #getGroupKey()} og
 * {@link #getNameKey()}, regnet med {@link TextKey}) og {@link #getOccurrence()} (den n'te linje med samme gruppe og
 * navn, 0 for den første) og ikke med id, så tilpasningen overlever, at opskriften rettes (en PUT giver nye
 * ingrediens-id'er). Står "hvidløg" to gange i samme gruppe, rammer en rettelse altså kun den ene. ADD er en ekstra linje, tolket som i formularen. CHANGE og ADD har en mængde til
 * {@link #getForPersons()} personer, som skaleres til dagens personer inkl. rester.
 *
 * <p>Laves med {@link #choose}, {@link #remove}, {@link #change} og {@link #add}. Hvilke tilpasninger, der stadig
 * passer til opskriften, regner DayIngredientsCalculator ud.
 */
@Entity
@Table(name = "recipe_adjustment")
public class RecipeAdjustment {

    /**
     * En mængde med enhed: "200 g", "3-4" (STK), "1 dåse" (PK + "dåse") eller "2 fed" (kun ord).
     *
     * @param amountMin laveste tal i et interval, ellers null
     */
    public record Amount(BigDecimal amountMin, BigDecimal amount, Unit unit, String unitLabel) {
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_meal_id")
    private PlanMeal planMeal;

    // Retten, tilpasningen er lavet til. Skifter dagen ret, slettes tilpasningen (WeekPlanService)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id")
    private Recipe recipe;

    private short position;

    @Enumerated(EnumType.STRING)
    private AdjustmentKind kind;

    private String groupName;

    private String name;

    private String groupKey;

    private String nameKey;

    private short occurrence;

    private String rawText;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id")
    private Item item;

    private BigDecimal amountMin;

    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private Unit unit;

    private String unitLabel;

    private String note;

    private Short forPersons;

    protected RecipeAdjustment() {
    }

    private RecipeAdjustment(PlanMeal planMeal, Recipe recipe, AdjustmentKind kind, String groupName, String name) {
        this.planMeal = Objects.requireNonNull(planMeal);
        this.recipe = Objects.requireNonNull(recipe);
        this.kind = kind;
        this.groupName = groupName;
        this.name = name;
    }

    /** CHOOSE, REMOVE og CHANGE: peger på ingrediensen med gruppe og navn. */
    private static RecipeAdjustment targeting(PlanMeal meal, Recipe recipe, AdjustmentKind kind,
                                              RecipeIngredient ingredient) {
        RecipeAdjustment a = new RecipeAdjustment(meal, recipe, kind, ingredient.getGroupName(), ingredient.getName());
        a.groupKey = groupKeyOf(ingredient.getGroupName());
        a.nameKey = nameKeyOf(ingredient.getName());
        a.occurrence = (short) occurrenceOf(recipe, ingredient);
        return a;
    }

    /** Samme gruppe og navn efter TextKey. */
    public static boolean sameKey(RecipeIngredient a, RecipeIngredient b) {
        return groupKeyOf(a.getGroupName()).equals(groupKeyOf(b.getGroupName()))
                && nameKeyOf(a.getName()).equals(nameKeyOf(b.getName()));
    }

    /**
     * Hvor mange linjer før {@code ingredient} i opskriften, der har samme gruppe og navn (0 for den første).
     *
     * @throws IllegalArgumentException hvis linjen ikke er i opskriften
     */
    public static int occurrenceOf(Recipe recipe, RecipeIngredient ingredient) {
        int n = 0;
        for (RecipeIngredient other : recipe.getIngredients()) {
            if (other == ingredient) {
                return n;
            }
            if (sameKey(other, ingredient)) {
                n++;
            }
        }
        throw new IllegalArgumentException("Linjen er ikke i opskriften");
    }

    /** Linjen i en "vælg selv"-gruppe er valgt i dag. */
    public static RecipeAdjustment choose(PlanMeal meal, Recipe recipe, RecipeIngredient ingredient) {
        return targeting(meal, recipe, AdjustmentKind.CHOOSE, ingredient);
    }

    /** Linjen er fjernet i dag. */
    public static RecipeAdjustment remove(PlanMeal meal, Recipe recipe, RecipeIngredient ingredient) {
        return targeting(meal, recipe, AdjustmentKind.REMOVE, ingredient);
    }

    /** Ny mængde ({@code amountMin} evt. null) i linjens egen enhed, til {@code forPersons} personer. */
    public static RecipeAdjustment change(PlanMeal meal, Recipe recipe, RecipeIngredient ingredient,
                                          BigDecimal amountMin, BigDecimal amount, int forPersons) {
        RecipeAdjustment a = targeting(meal, recipe, AdjustmentKind.CHANGE, ingredient);
        a.amountMin = amountMin;
        a.amount = Objects.requireNonNull(amount);
        a.unit = ingredient.getUnit();
        a.unitLabel = ingredient.getUnitLabel();
        a.forPersons = (short) forPersons;
        return a;
    }

    /** En ekstra linje i dag, tolket som i formularen, til {@code forPersons} personer. {@code item} kan være null. */
    public static RecipeAdjustment add(PlanMeal meal, Recipe recipe, String rawText, String name, Amount amount,
                                       String note, Item item, int forPersons) {
        RecipeAdjustment a = new RecipeAdjustment(meal, recipe, AdjustmentKind.ADD, null, name);
        a.rawText = Objects.requireNonNull(rawText);
        a.amountMin = amount.amountMin();
        a.amount = amount.amount();
        a.unit = amount.unit();
        a.unitLabel = amount.unitLabel();
        a.note = note;
        a.item = item;
        a.forPersons = (short) forPersons;
        return a;
    }

    /** Nøglen for en gruppe: TextKey af navnet, og "" uden gruppe (så det unikke indeks også virker uden gruppe). */
    public static String groupKeyOf(String groupName) {
        return groupName == null ? "" : TextKey.of(groupName);
    }

    /** Nøglen for et navn: TextKey af navnet, og "" uden navn. */
    public static String nameKeyOf(String name) {
        return name == null ? "" : TextKey.of(name);
    }

    /** Sættes, når tilpasningen gemmes: rækkefølgen, som den blev sendt. */
    public void setPosition(int position) {
        this.position = (short) position;
    }

    /**
     * Peger tilpasningen på denne ingrediens: samme gruppe og navn efter TextKey, og {@code occurrence} er linjens
     * nummer blandt opskriftens linjer med den gruppe og det navn? Altid false ved ADD.
     */
    public boolean targets(RecipeIngredient ingredient, int occurrence) {
        return kind != AdjustmentKind.ADD && this.occurrence == occurrence
                && groupKeyOf(ingredient.getGroupName()).equals(groupKey)
                && nameKeyOf(ingredient.getName()).equals(nameKey);
    }

    public Integer getId() {
        return id;
    }

    public PlanMeal getPlanMeal() {
        return planMeal;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    /** Rettens id uden at hente retten (Hibernate giver id'et fra proxyen). */
    public Integer getRecipeId() {
        return recipe.getId();
    }

    public short getPosition() {
        return position;
    }

    public AdjustmentKind getKind() {
        return kind;
    }

    public String getGroupName() {
        return groupName;
    }

    public String getName() {
        return name;
    }

    public String getGroupKey() {
        return groupKey;
    }

    public String getNameKey() {
        return nameKey;
    }

    /** Den n'te linje med samme gruppe og navn (0 for den første). 0 ved ADD. */
    public int getOccurrence() {
        return occurrence;
    }

    public String getRawText() {
        return rawText;
    }

    public Item getItem() {
        return item;
    }

    public BigDecimal getAmountMin() {
        return amountMin;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Unit getUnit() {
        return unit;
    }

    public String getUnitLabel() {
        return unitLabel;
    }

    public String getNote() {
        return note;
    }

    /** Antal personer, mængden er til (CHANGE og ADD), ellers null. */
    public Integer getForPersons() {
        return forPersons == null ? null : forPersons.intValue();
    }
}
