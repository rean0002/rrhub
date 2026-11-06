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

/**
 * Et andet navn for en vare, fx "fløde" for "Piskefløde 38%". Parseren (trin 4) matcher både navn og alias.
 * Svarer til tabellen "item_alias".
 */
@Entity
@Table(name = "item_alias")
public class ItemAlias {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id")
    private Household household;

    private String alias;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id")
    private Item item;

    protected ItemAlias() {
    }

    ItemAlias(Household household, String alias, Item item) {
        this.household = household;
        this.alias = alias;
        this.item = item;
    }

    public Integer getId() {
        return id;
    }

    public String getAlias() {
        return alias;
    }

    public Item getItem() {
        return item;
    }
}
