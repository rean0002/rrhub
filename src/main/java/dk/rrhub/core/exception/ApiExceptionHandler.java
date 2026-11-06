package dk.rrhub.core.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ensartede fejlsvar for hele API'et ({"message": ...} på dansk, se ApiError).
 *
 * Fanger bevidst ikke AccessDeniedException eller Exception generelt: 401/403 klares af Spring Security,
 * og uventede fejl giver Springs standardsvar 500 uden stakspor.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError notFound(NotFoundException e) {
        return ApiError.of(e.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError conflict(ConflictException e) {
        return withField(e.getMessage(), e.field());
    }

    /**
     * Sikkerhedsnet, hvis to ændrer det samme på én gang, og den ene række allerede er ændret eller slettet.
     * Opskrifter låses ved ret, favorit og slet (RecipeRepository.findForUpdate), så det bør ikke ske.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError concurrentChange(ObjectOptimisticLockingFailureException e) {
        log.info("Samtidig ændring afvist: {}", e.getPersistentClassName());
        return ApiError.of("Opskriften blev ændret samtidig. Hent den igen.");
    }

    @ExceptionHandler(InvalidInputException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidInput(InvalidInputException e) {
        if (!e.fields().isEmpty()) {
            return new ApiError(e.getMessage(), e.fields());
        }
        return withField(e.getMessage(), e.field());
    }

    /** Bean Validation på @Valid @RequestBody: første besked pr. felt. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalid(MethodArgumentNotValidException e) {
        Map<String, String> fields = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> fields.putIfAbsent(fieldName(error.getField()), error.getDefaultMessage()));
        return new ApiError("Ret de markerede felter.", fields);
    }

    /** Ugyldig JSON eller en værdi af forkert type, fx en ukendt enhed. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError unreadable(HttpMessageNotReadableException e) {
        if (e.getCause() instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            String field = mapping.getPath().getLast().getFieldName();
            if (field != null) {
                return new ApiError("Ret de markerede felter.", Map.of(field, "Ugyldig værdi."));
            }
        }
        return ApiError.of("Forespørgslen kunne ikke læses.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError typeMismatch(MethodArgumentTypeMismatchException e) {
        return ApiError.of("Ugyldig værdi i adressen.");
    }

    /** Sidste værn, fx når to gemmer samme navn på samme tid, og databasens unikke indeks slår til. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError dataIntegrity(DataIntegrityViolationException e) {
        log.info("Afvist af databasens regler: {}", e.getMostSpecificCause().getClass().getSimpleName());
        return ApiError.of("Ændringen strider mod data, der allerede findes. Hent siden igen og prøv igen.");
    }

    /**
     * Et element i en liste uden eget felt peger på listen: "ids[2]" -> "ids". Et felt i et element beholder hele
     * stien, så formularen kan finde den rigtige linje: "ingredients[3].stepIndex".
     */
    static String fieldName(String path) {
        if (!path.endsWith("]")) {
            return path;
        }
        return path.substring(0, path.lastIndexOf('['));
    }

    private static ApiError withField(String message, String field) {
        return field == null ? ApiError.of(message) : new ApiError(message, Map.of(field, message));
    }
}
