package dk.rrhub.core.model;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** En afdeling i butikken, som indkøbslisten sorteres efter. Svarer til tabellen "department". */
@Entity
@Table(name = "department")
public class Department {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id")
    private Household household;

    private String name;

    private short sortOrder;

    protected Department() {
    }

    public Department(Household household, String name, short sortOrder) {
        this.household = household;
        this.name = name;
        this.sortOrder = sortOrder;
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

    public short getSortOrder() {
        return sortOrder;
    }

    /** Afdelingens plads i butikken (1 = først). Sættes af DepartmentService. */
    public void changeSortOrder(short sortOrder) {
        this.sortOrder = sortOrder;
    }
}
