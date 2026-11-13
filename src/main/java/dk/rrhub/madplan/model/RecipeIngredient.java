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

/**
 * Én ingrediens i en opskrift, fx "3-4 andelår" eller "1 bundt koriander". Svarer til tabellen "recipe_ingredient".
 * Oprettes via {@link Recipe#addIngredient}.
 *
 * Uden vare ({@code item} null) er det en ukendt ingrediens, der kan kobles senere. {@code step} er det trin,
 * ingrediensen bruges i (højst ét), eller null.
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
     */
    public record Data(String group, String rawText, String name, BigDecimal amountMin, BigDecimal amount,
                       Unit unit, String unitLabel, String note) {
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

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "step_id")
    private RecipeStep step;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "component_recipe_id")
    private Recipe componentRecipe;

    protected RecipeIngredient() {
    }

    RecipeIngredient(Recipe recipe, short position, Data data, Item item, RecipeStep step, Recipe componentRecipe) {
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
        this.step = step;
        this.componentRecipe = componentRecipe;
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

    public RecipeStep getStep() {
        return step;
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
}
