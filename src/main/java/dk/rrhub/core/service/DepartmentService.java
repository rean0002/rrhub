package dk.rrhub.core.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.repository.DepartmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Husstandens afdelinger og deres rækkefølge i butikken. */
@Service
public class DepartmentService {

    private final DepartmentRepository departments;
    private final CurrentHousehold currentHousehold;

    public DepartmentService(DepartmentRepository departments, CurrentHousehold currentHousehold) {
        this.departments = departments;
        this.currentHousehold = currentHousehold;
    }

    @Transactional(readOnly = true)
    public List<Department> list() {
        return departments.findByHouseholdIdOrderBySortOrderAscIdAsc(currentHousehold.householdId());
    }

    /**
     * Sætter rækkefølgen: den første afdeling i listen får sort_order 1 osv.
     * Listen skal indeholde præcis husstandens afdelinger, hver én gang. Ellers ændres intet.
     *
     * @throws InvalidInputException hvis listen mangler en afdeling, har en for meget eller en dublet
     */
    @Transactional
    public List<Department> reorder(List<Integer> ids) {
        Map<Integer, Department> own = departments.findForUpdateByHouseholdId(currentHousehold.householdId())
                .stream().collect(Collectors.toMap(Department::getId, Function.identity()));
        Set<Integer> unique = new HashSet<>(ids);
        if (unique.size() != ids.size() || !unique.equals(own.keySet())) {
            throw new InvalidInputException("ids", "Listen skal indeholde alle husstandens afdelinger præcis én gang.");
        }
        for (int i = 0; i < ids.size(); i++) {
            own.get(ids.get(i)).changeSortOrder((short) (i + 1));
        }
        return ids.stream().map(own::get).toList();
    }
}
