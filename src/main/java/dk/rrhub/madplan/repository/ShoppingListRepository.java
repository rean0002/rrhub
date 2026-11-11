package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.ShoppingList;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface ShoppingListRepository extends JpaRepository<ShoppingList, Integer> {

    /** Ugens liste, hvis den er oprettet. Til GET, som aldrig opretter rækker. */
    Optional<ShoppingList> findByWeekPlanId(Integer weekPlanId);

    /**
     * Opretter ugens liste, hvis den ikke findes, i én sætning (ingen fejl fra UNIQUE (week_plan_id), hvis to gør det
     * samtidig).
     */
    @Modifying
    @Query(value = """
            INSERT INTO shopping_list (week_plan_id) VALUES (:weekPlanId)
            ON CONFLICT (week_plan_id) DO NOTHING""", nativeQuery = true)
    void insertIfMissing(Integer weekPlanId);

    /**
     * Ugens liste med rækken låst (SELECT ... FOR UPDATE), til transaktionen slutter. Alt, der ændrer listens linjer
     * (genberegning, afkrydsning, tilføj og slet), låser listen først. Så kommer de efter hinanden, revisionen tælles
     * aldrig forkert, og to afkrydsninger på forskellige linjer gemmes begge.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ShoppingList s where s.weekPlan.id = :weekPlanId")
    Optional<ShoppingList> findForUpdateByWeekPlanId(Integer weekPlanId);

    /** Som {@link #findForUpdateByWeekPlanId}, ud fra listens id. Til afkrydsning og sletning af én linje. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ShoppingList s where s.id = :id")
    Optional<ShoppingList> findForUpdate(Integer id);
}
