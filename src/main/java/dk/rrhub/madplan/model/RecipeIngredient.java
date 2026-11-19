package dk.rrhub.madplan.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Én ingrediens i en opskrift, fx "3-4 andelår" eller "1 bundt koriander". Svarer til tabellen "recipe_ingredient".
 * Oprettes via {@link Recipe#addIngredient}.
 *
 * Uden vare ({@code item} null) er det en ukendt ingrediens, der kan kobles senere. {@code steps} er de trin,
 * ingrediensen bruges i (tabellen "step_ingredient"), evt. ingen. Samme ingrediens kan stå ved flere trin ("skær
 * løget", "kom løget i gryden"), men tæller kun én gang på indkøbslisten.
 *
 * <p>{@code choosable}: linjen hører til en "vælg selv"-gruppe ("Fyld (vælg):", trin 7d), hvor man vælger for hver dag.
 * Gruppen er markeret på alle sine linjer (ens i hele gruppen).
 *
 * <p>Med {@code componentRecipe} er linjen en del-opskrift ("1 portion guacamole", trin 6h): {@code amount} er antal
 * gange, uden vare, enhed og interval, og {@code unitLabel} er "portion". Kun ét niveau: en del-opskrift har ikke selv
 * del-opskrifter (tjekkes i RecipeService).
 */
@Entity
@Table(name = "recipe_ingredient")
public class RecipeIngredient {

    /**
     * Ingrediensens egne felter (alt undtagen vare og trin).
     *
     * @param amountMin laveste tal i et interval ("3-4" giver 3), ellers null
     * @param amount    mængden (ved interval den høje værdi), eller null
     * @param unitLabel "fed", "skiver", eller pakkeordet ved unit PK ("dåse")
     * @param choosable linjen hører til en "vælg selv"-gruppe ("Fyld (vælg):", trin 7d). Kun med en gruppe
     */
    public record Data(String group, String rawText, String name, BigDecimal amountMin, BigDecimal amount,
                       Unit unit, String unitLabel, String note, boolean choosable) {

        /** Ikke i en "vælg selv"-gruppe. */
        public Data(String group, String rawText, String name, BigDecimal amountMin, BigDecimal amount,
                    Unit unit, String unitLabel, String note) {
            this(group, rawText, name, amountMin, amount, unit, unitLabel, note, false);
        }
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id")
    private Recipe recipe;

    private short position;

    private String groupName;

    private String rawText;

    private String name;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "item_id")
    private Item item;

    private BigDecimal amountMin;

    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    private Unit unit;

    private String unitLabel;

    private String note;

    // Hentes for op til 100 ingredienser ad gangen, så en opskrift ikke giver én forespørgsel pr. ingrediens.
    // Rækkefølgen er ligegyldig her; svaret sorterer efter trinnets position.
    @ManyToMany
    @JoinTable(name = "step_ingredient",
            joinColumns = @JoinColumn(name = "ingredient_id"),
            inverseJoinColumns = @JoinColumn(name = "step_id"))
    @BatchSize(size = 100)
    private Set<RecipeStep> steps = new LinkedHashSet<>();

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "component_recipe_id")
    private Recipe componentRecipe;

    private boolean choosable;

    protected RecipeIngredient() {
    }

    RecipeIngredient(Recipe recipe, short position, Data data, Item item, Collection<RecipeStep> steps,
                     Recipe componentRecipe) {
        this.recipe = recipe;
        this.position = position;
        this.groupName = data.group();
        this.rawText = data.rawText();
        this.name = data.name();
        this.amountMin = data.amountMin();
        this.amount = data.amount();
        this.unit = data.unit();
        this.unitLabel = data.unitLabel();
        this.note = data.note();
        this.item = item;
        this.steps.addAll(steps);
        this.componentRecipe = componentRecipe;
        this.choosable = data.choosable();
    }

    public Integer getId() {
        return id;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public short getPosition() {
        return position;
    }

    public String getGroupName() {
        return groupName;
    }

    public String getRawText() {
        return rawText;
    }

    public String getName() {
        return name;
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

    /** Trinene, ingrediensen bruges i, i vilkårlig rækkefølge. Tom, når den ikke er koblet til et trin. */
    public Set<RecipeStep> getSteps() {
        return Collections.unmodifiableSet(steps);
    }

    /** Del-opskriften, eller null for en almindelig ingrediens. Hentes dovent. */
    public Recipe getComponentRecipe() {
        return componentRecipe;
    }

    /** Del-opskriftens id uden at hente den (Hibernate giver id'et fra proxyen), eller null. */
    public Integer getComponentRecipeId() {
        return componentRecipe == null ? null : componentRecipe.getId();
    }

    public boolean isComponent() {
        return componentRecipe != null;
    }

    /**
     * Om linjen hører til en "vælg selv"-gruppe (trin 7d). Fra trin 7e tæller kun dagens valg i gruppen på
     * indkøbslisten (DayIngredientsCalculator); intet valgt giver intet fra gruppen.
     */
    public boolean isChoosable() {
        return choosable;
    }
}
