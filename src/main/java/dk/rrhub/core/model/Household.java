package dk.rrhub.core.model;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Husstanden. Alle data hører til en husstand. Svarer til tabellen "household". */
@Entity
@Table(name = "household")
public class Household {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    private String name;

    // Antal personer, når en dag sættes til hjemme (1-20)
    private short defaultPersons = 2;

    protected Household() {
    }

    public Household(String name) {
        this.name = name;
    }

    public Integer getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public short getDefaultPersons() {
        return defaultPersons;
    }
}
