package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.PlanMeal;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PlanMealRepository extends JpaRepository<PlanMeal, Integer> {

    /**
     * Rettens id på dagen uden lås, eller tom (dagen er ude, tom eller rester). Bruges før låsene, så retten kan låses
     * før ugen (WeekPlanService, trin 7e); kalderen tjekker igen efter låsene.
     */
    @Query("""
            select r.id from PlanMeal m left join m.recipe r
            where m.weekPlan.household.id = :householdId and m.weekPlan.weekStart = :weekStart
              and m.dayOfWeek = :dayOfWeek""")
    Optional<Integer> findRecipeId(Integer householdId, LocalDate weekStart, short dayOfWeek);

    /** Ugens dage med deres retter, sorteret efter ugedag. Til visning. */
    @Query("""
            select m from PlanMeal m left join fetch m.recipe
            where m.weekPlan.id = :weekPlanId order by m.dayOfWeek""")
    List<PlanMeal> findWithRecipes(Integer weekPlanId);

    /**
     * Ugens dage med retter, ingredienser, varer og varernes afdelinger i én forespørgsel. Til beregning af
     * indkøbslisten (ShoppingListCalculator), uden en forespørgsel pr. ret eller vare.
     */
    @Query("""
            select distinct m from PlanMeal m
            left join fetch m.recipe r left join fetch r.ingredients i
            left join fetch i.item it left join fetch it.department
            where m.weekPlan.id = :weekPlanId""")
    List<PlanMeal> findForShoppingList(Integer weekPlanId);

    /**
     * Ugens dage med rækkerne låst (SELECT ... FOR UPDATE). Ugen er allerede låst; låsen på dagene gør, at en
     * opskrift, der slettes samtidig, venter (dens ON DELETE SET NULL ændrer kildedagen), så en restedag aldrig
     * gemmes mod en kilde, der lige har mistet sin ret. Uden join fetch, fordi FOR UPDATE ikke må stå på den
     * valgfri side af en ydre join.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from PlanMeal m where m.weekPlan.id = :weekPlanId order by m.dayOfWeek")
    List<PlanMeal> findForUpdate(Integer weekPlanId);

    /**
     * Låser alle dage i de uger, hvor opskriften er planlagt, sorteret efter uge og dag, og giver deres id'er.
     * Kaldes af RecipeService.delete, efter at opskriften er låst og før den slettes. Så låser sletningen i samme
     * rækkefølge som WeekPlanService (ret, derefter dage efter uge og dag), og databasens ON DELETE SET NULL og
     * oprydningen af restedage bagefter rammer kun rækker, som sletningen allerede har låst. Det udelukker deadlocks
     * mellem en sletning og en samtidig planlægning.
     */
    @Query(value = """
            SELECT m.id FROM plan_meal m
            WHERE m.week_plan_id IN (SELECT u.week_plan_id FROM plan_meal u WHERE u.recipe_id = :recipeId)
            ORDER BY m.week_plan_id, m.day_of_week
            FOR UPDATE""", nativeQuery = true)
    List<Integer> lockWeeksUsingRecipe(Integer recipeId);

    /**
     * Tømmer restedage i husstanden, hvis kildedag ikke længere har en ret. Kaldes, når en opskrift er slettet:
     * databasen sætter da kildedagens recipe_id til NULL (ON DELETE SET NULL), og restedagene skal følge med, ligesom
     * når kildedagen selv slettes. Giver antallet af tømte dage.
     */
    @Modifying(flushAutomatically = true)
    @Query(value = """
            UPDATE plan_meal l SET leftovers_from_id = NULL
            FROM plan_meal s JOIN week_plan w ON w.id = s.week_plan_id
            WHERE l.leftovers_from_id = s.id AND s.recipe_id IS NULL AND w.household_id = :householdId""",
            nativeQuery = true)
    int clearLeftoversWithoutRecipe(Integer householdId);
}
