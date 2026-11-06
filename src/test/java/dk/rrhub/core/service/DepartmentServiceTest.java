package dk.rrhub.core.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.repository.DepartmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Afdelingernes rækkefølge: listen skal indeholde præcis husstandens afdelinger. */
class DepartmentServiceTest {

    private final DepartmentRepository repository = mock(DepartmentRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final DepartmentService service = new DepartmentService(repository, current);

    private Department a;
    private Department b;
    private Department c;

    @BeforeEach
    void setUp() {
        Household household = new Household("Testhusstand");
        a = department(household, "A", 1, 11);
        b = department(household, "B", 2, 12);
        c = department(household, "C", 3, 13);
        when(current.householdId()).thenReturn(1);
        when(repository.findForUpdateByHouseholdId(1)).thenReturn(List.of(a, b, c));
    }

    private static Department department(Household household, String name, int sortOrder, int id) {
        Department d = new Department(household, name, (short) sortOrder);
        ReflectionTestUtils.setField(d, "id", id);
        return d;
    }

    @Test
    void sætterRækkefølge1TilN() {
        List<Department> result = service.reorder(List.of(13, 11, 12));
        assertEquals(List.of(c, a, b), result);
        assertEquals(1, c.getSortOrder());
        assertEquals(2, a.getSortOrder());
        assertEquals(3, b.getSortOrder());
    }

    @Test
    void manglendeAfdelingGiver400() {
        assertThrows(InvalidInputException.class, () -> service.reorder(List.of(11, 12)));
        assertEquals(1, a.getSortOrder()); // intet ændret
    }

    @Test
    void fremmedAfdelingGiver400() {
        assertThrows(InvalidInputException.class, () -> service.reorder(List.of(11, 12, 99)));
    }

    @Test
    void dubletGiver400() {
        assertThrows(InvalidInputException.class, () -> service.reorder(List.of(11, 12, 13, 13)));
        assertThrows(InvalidInputException.class, () -> service.reorder(List.of(11, 11, 12)));
    }
}
