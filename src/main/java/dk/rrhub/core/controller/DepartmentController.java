package dk.rrhub.core.controller;

import dk.rrhub.core.dto.DepartmentResponse;
import dk.rrhub.core.dto.OrderRequest;
import dk.rrhub.core.service.DepartmentService;
import jakarta.validation.Valid;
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
