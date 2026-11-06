package dk.rrhub.core.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * Fejlsvaret fra API'et: en dansk besked, der kan vises for brugeren, og evt. en besked pr. felt,
 * så formularen kan vise fejlen ved det rigtige felt. Fx {"message": "...", "fields": {"name": "..."}}.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ApiError(String message, Map<String, String> fields) {

    public static ApiError of(String message) {
        return new ApiError(message, Map.of());
    }
}
