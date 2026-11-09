package dk.rrhub.madplan.repository;

import dk.rrhub.madplan.model.WeekPlan;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;

public interface WeekPlanRepository extends JpaRepository<WeekPlan, Integer> {

    /** Ugen, hvis den er oprettet. Bruges ved GET, som aldrig opretter rækker. */
    Optional<WeekPlan> findByHouseholdIdAndWeekStart(Integer householdId, LocalDate weekStart);

    /**
     * Opretter ugen, hvis den ikke findes, i én sætning. Gemmer to samtidig den første dag i en ny uge, opretter den
     * ene ugen, og den anden gør ingenting (ingen fejl fra UNIQUE (household_id, week_start)).
     */
    @Modifying
    @Query(value = """
            INSERT INTO week_plan (household_id, week_start) VALUES (:householdId, :weekStart)
            ON CONFLICT (household_id, week_start) DO NOTHING""", nativeQuery = true)
    void insertIfMissing(Integer householdId, LocalDate weekStart);

    /**
     * Ugen med rækken låst (SELECT ... FOR UPDATE), til transaktionen slutter. Alle ændringer af ugens dage låser
     * ugen først, så to, der planlægger samtidig, kommer efter hinanden: den sidste vinder pr. dag, og reglerne for
     * rester (som går på tværs af dage) brydes aldrig.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from WeekPlan w where w.household.id = :householdId and w.weekStart = :weekStart")
    Optional<WeekPlan> findForUpdate(Integer householdId, LocalDate weekStart);
}
