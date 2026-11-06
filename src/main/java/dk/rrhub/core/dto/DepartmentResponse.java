package dk.rrhub.core.dto;

import dk.rrhub.core.model.Department;

public record DepartmentResponse(Integer id, String name, short sortOrder) {
    public static DepartmentResponse of(Department d) {
        return new DepartmentResponse(d.getId(), d.getName(), d.getSortOrder());
    }
}
