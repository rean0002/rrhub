package dk.rrhub.madplan.model;

import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** En vare i husstandens katalog, fx "Hakkede tomater, 1 dåse". Svarer til tabellen "item". */
@Entity
@Table(name = "item")
public class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id")
    private Household household;

    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id")
    private Department department;

    // Pakkens enhed
    @Enumerated(EnumType.STRING)
    private Unit unit;

    // NULL = ukendt pakkestørrelse; så vises kun den summerede mængde på listen
    private BigDecimal packageSize;

    // "bakke", "dåse", "pose"
    private String packageLabel;

    // Basisvare (salt, vand …): kommer aldrig automatisk på indkøbslisten
    @Column(name = "is_staple")
    private boolean staple;

    // Databasen sletter også aliasserne (ON DELETE CASCADE), men JPA skal vide det for at holde listen ajour
    @OneToMany(mappedBy = "item", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("alias")
    private List<ItemAlias> aliases = new ArrayList<>();

    protected Item() {
    }

    public Item(Household household, String name, Department department, Unit unit,
                BigDecimal packageSize, String packageLabel, boolean staple) {
        this.household = household;
        update(name, department, unit, packageSize, packageLabel, staple);
    }

    public final void update(String name, Department department, Unit unit,
                             BigDecimal packageSize, String packageLabel, boolean staple) {
        this.name = name;
        this.department = department;
        this.unit = unit;
        this.packageSize = packageSize;
        this.packageLabel = packageLabel;
        this.staple = staple;
    }

    public ItemAlias addAlias(String alias) {
        ItemAlias itemAlias = new ItemAlias(household, alias, this);
        aliases.add(itemAlias);
        return itemAlias;
    }

    public void removeAlias(ItemAlias alias) {
        aliases.remove(alias);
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

    public Department getDepartment() {
        return department;
    }

    public Unit getUnit() {
        return unit;
    }

    public BigDecimal getPackageSize() {
        return packageSize;
    }

    public String getPackageLabel() {
        return packageLabel;
    }

    public boolean isStaple() {
        return staple;
    }

    public List<ItemAlias> getAliases() {
        return aliases;
    }
}
