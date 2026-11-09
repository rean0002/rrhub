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

/**
 * Et måltid (aftensmad) på en dag i ugen. Svarer til tabellen "plan_meal". Findes rækken, er man hjemme den dag.
 *
 * Dagen er en af tre ting: en ret ({@link #getRecipe()}), rester fra en tidligere dag ({@link #getLeftoversFrom()})
 * eller tom (hjemme, men intet valgt endnu). Den kan aldrig være både ret og rester (CHECK i schema.sql og
 * {@link #plan}). At kilden ligger tidligere i samme uge og selv har en ret, tjekker WeekPlanService, fordi det
 * kræver ugens andre dage.
 */
@Entity
@Table(name = "plan_meal")
public class PlanMeal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "week_plan_id")
    private WeekPlan weekPlan;

    // 1 = mandag ... 7 = søndag
    private short dayOfWeek;

    @Enumerated(EnumType.STRING)
    private MealType mealType = MealType.DINNER;

    private short persons;

    // NULL ved rester eller en tom dag. Slettes opskriften, bliver den NULL (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recipe_id")
    private Recipe recipe;

    // Kildedagen ved rester. Slettes kildedagen, bliver den NULL (ON DELETE SET NULL), og dagen er tom
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "leftovers_from_id")
    private PlanMeal leftoversFrom;

    protected PlanMeal() {
    }

    public PlanMeal(WeekPlan weekPlan, short dayOfWeek, short persons) {
        this.weekPlan = weekPlan;
        this.dayOfWeek = dayOfWeek;
        this.persons = persons;
    }

    /**
     * Sætter personer og enten en ret, rester eller ingen af delene (tom dag).
     *
     * @throws IllegalArgumentException hvis både ret og rester er sat, eller dagen peger på sig selv
     */
    public void plan(short persons, Recipe recipe, PlanMeal leftoversFrom) {
        if (recipe != null && leftoversFrom != null) {
            throw new IllegalArgumentException("En dag kan ikke både have en ret og rester");
        }
        if (leftoversFrom == this) {
            throw new IllegalArgumentException("En dag kan ikke være rester fra sig selv");
        }
        this.persons = persons;
        this.recipe = recipe;
        this.leftoversFrom = leftoversFrom;
    }

    /** Dagen er ikke længere rester og bliver tom (hjemme, intet valgt). */
    public void clearLeftovers() {
        leftoversFrom = null;
    }

    public boolean isLeftovers() {
        return leftoversFrom != null;
    }

    /** Andre dage må spise rester herfra: dagen har selv en ret og er ikke rester. */
    public boolean canBeLeftoversSource() {
        return recipe != null && leftoversFrom == null;
    }

    /** Spiser denne dag rester fra {@code source}? Sammenligner også på id, da kilden kan være en Hibernate-proxy. */
    public boolean isLeftoversFrom(PlanMeal source) {
        if (leftoversFrom == null || source == null) {
            return false;
        }
        return leftoversFrom == source
                || (source.getId() != null && source.getId().equals(leftoversFrom.getId()));
    }

    public Integer getId() {
        return id;
    }

    public WeekPlan getWeekPlan() {
        return weekPlan;
    }

    public short getDayOfWeek() {
        return dayOfWeek;
    }

    public MealType getMealType() {
        return mealType;
    }

    public short getPersons() {
        return persons;
    }

    public Recipe getRecipe() {
        return recipe;
    }

    public PlanMeal getLeftoversFrom() {
        return leftoversFrom;
    }
}
