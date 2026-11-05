package dk.rrhub.core;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Afdelingerne i butikken og deres rækkefølge, som indkøbslisten sorteres efter. */
@RestController
@RequestMapping("/api/departments")
public class DepartmentController {

    public record DepartmentResponse(Integer id, String name, short sortOrder) {
        static DepartmentResponse of(Department d) {
            return new DepartmentResponse(d.getId(), d.getName(), d.getSortOrder());
        }
    }

    /** Afdelingernes id'er i den ønskede rækkefølge. */
    public record OrderRequest(
            @NotEmpty(message = "Angiv afdelingernes rækkefølge.")
            @Size(max = 100, message = "For mange afdelinger.")
            List<@NotNull(message = "Et id mangler.") Integer> ids) {
    }

    private final DepartmentService service;

    public DepartmentController(DepartmentService service) {
        this.service = service;
    }

    @GetMapping
    public List<DepartmentResponse> list() {
        return service.list().stream().map(DepartmentResponse::of).toList();
    }

    @PutMapping("/order")
    public List<DepartmentResponse> reorder(@Valid @RequestBody OrderRequest request) {
        return service.reorder(request.ids()).stream().map(DepartmentResponse::of).toList();
    }
}
