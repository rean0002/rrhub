package dk.rrhub.core.model;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

/** Et medlem af husstanden, koblet til en bruger i Clerk. Svarer til tabellen "app_user". */
@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id")
    private Household household;

    private String clerkUserId;

    // Vises fx som "Købt af B"
    private String initials;

    // Sættes her, fordi Hibernate sender alle kolonner med i sin INSERT (databasens default bruges ikke)
    private OffsetDateTime createdAt = OffsetDateTime.now();

    protected AppUser() {
    }

    public AppUser(Household household, String clerkUserId, String initials) {
        this.household = household;
        this.clerkUserId = clerkUserId;
        this.initials = initials;
    }

    public Integer getId() {
        return id;
    }

    public Household getHousehold() {
        return household;
    }

    public String getClerkUserId() {
        return clerkUserId;
    }

    public String getInitials() {
        return initials;
    }

    /** Initialerne kommer fra HOUSEHOLD_MEMBERS og kan ændres der. */
    public void changeInitials(String initials) {
        this.initials = initials;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }
}
