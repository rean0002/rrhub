package dk.rrhub.madplan.model;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** Ét trin i en opskrift. position starter ved 0. Svarer til tabellen "recipe_step". Oprettes via {@link Recipe#addStep}. */
@Entity
@Table(name = "recipe_step")
public class RecipeStep {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipe_id")
    private Recipe recipe;

    private short position;

    private String text;

    protected RecipeStep() {
    }

    RecipeStep(Recipe recipe, short position, String text) {
        this.recipe = recipe;
        this.position = position;
        this.text = text;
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

    public String getText() {
        return text;
    }
}
