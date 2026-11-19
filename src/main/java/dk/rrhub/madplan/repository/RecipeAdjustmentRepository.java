package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.RecipeAdjustment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface RecipeAdjustmentRepository extends JpaRepository<RecipeAdjustment, Integer> {

    /**
     * Alle tilpasninger i ugen med de tilføjede linjers varer og afdelinger i én forespørgsel. Til indkøbslisten og
     * ugens mærker. Husstanden følger ugen, som kalderen allerede har fundet for husstanden.
     */
    @Query("""
            select a from RecipeAdjustment a left join fetch a.item it left join fetch it.department
            where a.planMeal.weekPlan.id = :weekPlanId order by a.planMeal.id, a.position""")
    List<RecipeAdjustment> findForWeek(Integer weekPlanId);

    /** Dagens tilpasninger med de tilføjede linjers varer, i rækkefølge. */
    @Query("""
            select a from RecipeAdjustment a left join fetch a.item
            where a.planMeal.id = :planMealId order by a.position""")
    List<RecipeAdjustment> findForMeal(Integer planMealId);

    /**
     * Sletter dagens tilpasning: når dagen skifter ret, eller før en ny tilpasning gemmes. Kører med det samme (før
     * de nye rækker indsættes), så det unikke indeks ikke rammes. Giver antallet af slettede rækker.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("delete from RecipeAdjustment a where a.planMeal.id = :planMealId")
    int deleteForMeal(Integer planMealId);
}
