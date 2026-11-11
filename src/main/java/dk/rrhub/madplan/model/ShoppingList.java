package dk.rrhub.madplan.model;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

/**
 * Ugens indkøbsliste (trin 9). Svarer til tabellen "shopping_list". Én pr. uge; linjerne
 * ({@link ShoppingListLine}) hentes for sig.
 *
 * <p>{@code revision} tælles op i samme transaktion ved hver ændring af listens linjer ({@link #bumpRevision}). Den,
 * der ændrer linjerne, har altid låst rækken først (ShoppingListRepository.findForUpdate), så to samtidige ændringer
 * kommer efter hinanden og aldrig mister en optælling.
 */
@Entity
@Table(name = "shopping_list")
public class ShoppingList {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "week_plan_id")
    private WeekPlan weekPlan;

    private long revision;

    // Sidste genberegning ud fra ugeplanen; null, hvis listen kun har manuelle linjer
    private OffsetDateTime generatedAt;

    protected ShoppingList() {
    }

    public ShoppingList(WeekPlan weekPlan) {
        this.weekPlan = weekPlan;
    }

    /** Listen er ændret: klienter, der poller med en ældre revision, får hele listen igen. */
    public void bumpRevision() {
        revision++;
    }

    public void markGenerated(OffsetDateTime at) {
        generatedAt = at;
    }

    public Integer getId() {
        return id;
    }

    public WeekPlan getWeekPlan() {
        return weekPlan;
    }

    public long getRevision() {
        return revision;
    }

    public OffsetDateTime getGeneratedAt() {
        return generatedAt;
    }
}
