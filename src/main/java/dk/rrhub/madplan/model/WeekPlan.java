package dk.rrhub.madplan.model;

import dk.rrhub.core.model.Household;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDate;

/**
 * En uge i husstandens madplan. Svarer til tabellen "week_plan". {@code weekStart} er altid en mandag (CHECK i
 * schema.sql). Ugen oprettes først, når en dag gemmes (WeekPlanRepository.insertIfMissing), så det at kigge på en
 * uge aldrig opretter rækker. Dagene ({@link PlanMeal}) hentes for sig og er ikke en liste her.
 */
@Entity
@Table(name = "week_plan")
public class WeekPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id")
    private Household household;

    private LocalDate weekStart;

    protected WeekPlan() {
    }

    public WeekPlan(Household household, LocalDate weekStart) {
        this.household = household;
        this.weekStart = weekStart;
    }

    public Integer getId() {
        return id;
    }

    public Household getHousehold() {
        return household;
    }

    public LocalDate getWeekStart() {
        return weekStart;
    }
}
