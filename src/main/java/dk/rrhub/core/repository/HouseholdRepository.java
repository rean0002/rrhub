package dk.rrhub.core.repository;

import dk.rrhub.core.model.Household;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HouseholdRepository extends JpaRepository<Household, Integer> {

    /** Husstanden. I v1 er der kun én, som schema.sql indsætter. */
    Optional<Household> findFirstByOrderByIdAsc();
}
