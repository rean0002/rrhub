package dk.rrhub.core.repository;

import dk.rrhub.core.model.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface AppUserRepository extends JpaRepository<AppUser, Integer> {

    Optional<AppUser> findByClerkUserId(String clerkUserId);

    /** Henter også husstanden, så den kan bruges uden for en transaktion (open-in-view er slået fra). */
    @Query("select u from AppUser u join fetch u.household where u.clerkUserId = :clerkUserId")
    Optional<AppUser> findWithHouseholdByClerkUserId(String clerkUserId);
}
