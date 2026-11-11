package dk.rrhub.core.repository;

import dk.rrhub.core.model.Department;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface DepartmentRepository extends JpaRepository<Department, Integer> {

    List<Department> findByHouseholdIdOrderBySortOrderAscIdAsc(Integer householdId);

    Optional<Department> findByIdAndHouseholdId(Integer id, Integer householdId);

    /** Fx Kolonial, hvor ukendte ingredienser og manuelle linjer uden afdeling lægges. */
    Optional<Department> findByHouseholdIdAndName(Integer householdId, String name);

    /** Låser husstandens afdelinger, så to samtidige ændringer af rækkefølgen ikke blandes sammen. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Department d where d.household.id = :householdId")
    List<Department> findForUpdateByHouseholdId(Integer householdId);
}
