package dk.rrhub.madplan.model;

import dk.rrhub.core.model.Household;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * En ret med trin og ingredienser. Svarer til tabellen "recipe".
 *
 * Opskriften ejer sine trin og ingredienser: de gemmes og slettes sammen med den, og en PUT erstatter dem alle
 * ({@link #clearContent()} og derefter {@link #addStep} / {@link #addIngredient}). Begge lister er sorteret efter
 * position, som starter ved 0.
 */
@Entity
@Table(name = "recipe")
public class Recipe {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id")
    private Household household;

    private String name;

    private short servings;

    // Kun http(s), se CHECK i schema.sql
    private String sourceUrl;

    // Tips til sidst
    private String notes;

    @Column(name = "is_favorite")
    private boolean favorite;

    // NULL = intet billede, ellers findes en række i recipe_image (RecipeImage); bruges også som ?v= til cache
    private OffsetDateTime imageUpdatedAt;

    // Sættes her, fordi Hibernate sender alle kolonner med i sin INSERT (databasens default bruges ikke)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    private OffsetDateTime updatedAt = createdAt;

    // En ingrediens peger på sine trin (step_ingredient). RecipeService gemmer derfor trinene (flush), før
    // ingredienserne lægges på; Hibernate kaskaderer ikke nødvendigvis i feltrækkefølge.
    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<RecipeStep> steps = new ArrayList<>();

    @OneToMany(mappedBy = "recipe", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<RecipeIngredient> ingredients = new ArrayList<>();

    protected Recipe() {
    }

    public Recipe(Household household, String name, short servings, String sourceUrl, String notes) {
        this.household = household;
        update(name, servings, sourceUrl, notes);
    }

    public final void update(String name, short servings, String sourceUrl, String notes) {
        this.name = name;
        this.servings = servings;
        this.sourceUrl = sourceUrl;
        this.notes = notes;
        this.updatedAt = OffsetDateTime.now();
    }

    public void setFavorite(boolean favorite) {
        this.favorite = favorite;
        this.updatedAt = OffsetDateTime.now();
    }

    /**
     * Markerer, at billedet er gemt eller erstattet, og giver tidspunktet, der bliver billedets version (?v=).
     * Tidspunktet er i hele millisekunder (som imageVersion) og altid senere end det forrige, så et nyt billede
     * aldrig får samme version som det gamle, heller ikke inden for samme millisekund.
     */
    public OffsetDateTime imageReplaced(OffsetDateTime now) {
        OffsetDateTime version = now.truncatedTo(ChronoUnit.MILLIS);
        if (imageUpdatedAt != null && !version.isAfter(imageUpdatedAt)) {
            version = imageUpdatedAt.truncatedTo(ChronoUnit.MILLIS).plus(1, ChronoUnit.MILLIS);
        }
        imageUpdatedAt = version;
        return version;
    }

    /** Retten har ikke længere et billede. */
    public void imageRemoved() {
        imageUpdatedAt = null;
    }

    public boolean hasImage() {
        return imageUpdatedAt != null;
    }

    /** Fjerner alle trin og ingredienser (orphanRemoval sletter dem ved næste flush). */
    public void clearContent() {
        ingredients.clear();
        steps.clear();
    }

    /** Tilføjer et trin sidst. */
    public RecipeStep addStep(String text) {
        RecipeStep step = new RecipeStep(this, (short) steps.size(), text);
        steps.add(step);
        return step;
    }

    /** Tilføjer en ingrediens sidst ved højst ét trin. {@code step} skal være et af opskriftens egne trin, eller null. */
    public RecipeIngredient addIngredient(RecipeIngredient.Data data, Item item, RecipeStep step) {
        return addIngredient(data, item, step == null ? List.of() : List.of(step), null);
    }

    /**
     * Tilføjer en ingrediens sidst ved trinene {@code usedIn} (opskriftens egne, evt. ingen), evt. som del-opskrift
     * ({@code componentRecipe}, trin 6h). Reglerne for del-opskrifter (husstand, ét niveau, ingen vare) tjekkes af
     * RecipeService; her kun, at trinene er rettens egne, og at retten ikke bruger sig selv.
     */
    public RecipeIngredient addIngredient(RecipeIngredient.Data data, Item item, Collection<RecipeStep> usedIn,
                                          Recipe componentRecipe) {
        for (RecipeStep step : usedIn) {
            if (step.getRecipe() != this) {
                throw new IllegalArgumentException("Trinnet hører til en anden opskrift");
            }
        }
        if (componentRecipe == this) {
            throw new IllegalArgumentException("En opskrift kan ikke bruge sig selv");
        }
        RecipeIngredient ingredient = new RecipeIngredient(this, (short) ingredients.size(), data, item, usedIn,
                componentRecipe);
        ingredients.add(ingredient);
        return ingredient;
    }

    /** Antal ingredienser uden en vare i kataloget ("1 skal tjekkes"). En del-opskrift tæller ikke med. */
    public int unknownCount() {
        return (int) ingredients.stream().filter(i -> i.getItem() == null && !i.isComponent()).count();
    }

    public Integer getId() {
        return id;
    }

    public Household getHousehold() {
        return household;
    }

    public String getName() {
        return name;
    }

    public short getServings() {
        return servings;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public String getNotes() {
        return notes;
    }

    public boolean isFavorite() {
        return favorite;
    }

    public OffsetDateTime getImageUpdatedAt() {
        return imageUpdatedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public List<RecipeStep> getSteps() {
        return Collections.unmodifiableList(steps);
    }

    public List<RecipeIngredient> getIngredients() {
        return Collections.unmodifiableList(ingredients);
    }
}
