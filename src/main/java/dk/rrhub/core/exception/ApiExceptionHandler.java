package dk.rrhub.core.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Ensartede fejlsvar for hele API'et ({"message": ...} på dansk, se ApiError).
 *
 * Alle svar har eksplicit {@code Content-Type: application/json} ({@link #json}), så fejlen kan skrives, uanset
 * hvad klienten har bedt om i Accept. Ellers ville fx en 404 på {@code GET .../image} med
 * {@code Accept: image/jpeg} blive til en 500, fordi en ApiError ikke kan skrives som et billede.
 *
 * Fanger bevidst ikke AccessDeniedException eller Exception generelt: 401/403 klares af Spring Security,
 * og uventede fejl giver Springs standardsvar 500 uden stakspor.
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiError> notFound(NotFoundException e) {
        return json(HttpStatus.NOT_FOUND, ApiError.of(e.getMessage()));
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ApiError> conflict(ConflictException e) {
        return json(HttpStatus.CONFLICT, withField(e.getMessage(), e.field()));
    }

    /**
     * Sikkerhedsnet, hvis to ændrer det samme på én gang, og den ene række allerede er ændret eller slettet.
     * Opskrifter låses ved ret, favorit og slet (RecipeRepository.findForUpdate), så det bør ikke ske.
     */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> concurrentChange(ObjectOptimisticLockingFailureException e) {
        log.info("Samtidig ændring afvist: {}", e.getPersistentClassName());
        return json(HttpStatus.CONFLICT, ApiError.of("Opskriften blev ændret samtidig. Hent den igen."));
    }

    /**
     * Databasen opgav en lås (deadlock eller timeout). Ugeplanen og sletning af opskrifter låser i samme rækkefølge,
     * så det bør ikke ske; sker det alligevel, giver det en besked og ikke 500, og det logges som WARN med SQLState.
     */
    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ApiError> lockFailure(PessimisticLockingFailureException e) {
        // WARN: en deadlock eller låse-timeout skal ikke ske ved normal brug, så den skal kunne findes i loggen
        log.warn("Samtidig ændring afbrudt af databasen: {} (SQLState {})",
                e.getMostSpecificCause().getClass().getSimpleName(), sqlState(e));
        return json(HttpStatus.CONFLICT, ApiError.of("Nogen ændrede det samme på samme tid. Prøv igen."));
    }

    @ExceptionHandler(InvalidInputException.class)
    public ResponseEntity<ApiError> invalidInput(InvalidInputException e) {
        if (!e.fields().isEmpty()) {
            return json(HttpStatus.BAD_REQUEST, new ApiError(e.getMessage(), e.fields()));
        }
        return json(HttpStatus.BAD_REQUEST, withField(e.getMessage(), e.field()));
    }

    /** Bean Validation på @Valid @RequestBody: første besked pr. felt. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalid(MethodArgumentNotValidException e) {
        Map<String, String> fields = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors()
                .forEach(error -> fields.putIfAbsent(fieldName(error.getField()), error.getDefaultMessage()));
        // En fejl uden felt (fx "Siden er forældet." fra RecipeRequestValidator) bliver svarets besked
        String message = e.getBindingResult().getGlobalErrors().stream()
                .map(ObjectError::getDefaultMessage).filter(Objects::nonNull).findFirst()
                .orElse("Ret de markerede felter.");
        return json(HttpStatus.BAD_REQUEST, new ApiError(message, fields));
    }

    /** Ugyldig JSON eller en værdi af forkert type, fx en ukendt enhed. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException e) {
        if (e.getCause() instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            String field = mapping.getPath().getLast().getFieldName();
            if (field != null) {
                return json(HttpStatus.BAD_REQUEST,
                        new ApiError("Ret de markerede felter.", Map.of(field, "Ugyldig værdi.")));
            }
        }
        return json(HttpStatus.BAD_REQUEST, ApiError.of("Forespørgslen kunne ikke læses."));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException e) {
        return json(HttpStatus.BAD_REQUEST, ApiError.of("Ugyldig værdi i adressen."));
    }

    /** Fx et billede over 1 MB, som servicen selv opdager (JpegSanitizer). */
    @ExceptionHandler(TooLargeException.class)
    public ResponseEntity<ApiError> tooLarge(TooLargeException e) {
        return json(HttpStatus.PAYLOAD_TOO_LARGE, ApiError.of(e.getMessage()));
    }

    /**
     * En upload over spring.servlet.multipart.max-file-size eller max-request-size. Spring stopper den, mens
     * forespørgslen læses, før controlleren kaldes. Uden denne handler ville det give 500.
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiError> uploadTooLarge(MaxUploadSizeExceededException e) {
        return json(HttpStatus.PAYLOAD_TOO_LARGE, ApiError.of("Billedet er for stort. Det må højst fylde 1 MB."));
    }

    /** Fx en fil, der ikke er en JPEG, som serveren kan læse. */
    @ExceptionHandler(UnsupportedFormatException.class)
    public ResponseEntity<ApiError> unsupportedFormat(UnsupportedFormatException e) {
        return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ApiError.of(e.getMessage()));
    }

    /** Multipart uden det forventede felt, fx {@code image}. */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiError> missingPart(MissingServletRequestPartException e) {
        String field = e.getRequestPartName();
        return json(HttpStatus.BAD_REQUEST, new ApiError("Vælg et billede.", Map.of(field, "Vælg et billede.")));
    }

    /** En multipart-forespørgsel, der ikke kan læses. Uden denne handler ville det give 500. */
    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiError> unreadableMultipart(MultipartException e) {
        return json(HttpStatus.BAD_REQUEST, ApiError.of("Forespørgslen kunne ikke læses."));
    }

    /** En Content-Type, som endpointet ikke tager imod, fx en JPEG sendt direkte i stedet for som multipart. */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> mediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        return json(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ApiError.of("Forespørgslen har et format, serveren ikke tager imod."));
    }

    /** Serveren omkoder allerede det højeste antal billeder. Klienten kan prøve igen om lidt. */
    @ExceptionHandler(ServiceBusyException.class)
    public ResponseEntity<ApiError> busy(ServiceBusyException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header("Retry-After", "5")
                .contentType(MediaType.APPLICATION_JSON)
                .body(ApiError.of(e.getMessage()));
    }

    /** Sidste værn, fx når to gemmer samme navn på samme tid, og databasens unikke indeks slår til. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> dataIntegrity(DataIntegrityViolationException e) {
        log.info("Afvist af databasens regler: {}", e.getMostSpecificCause().getClass().getSimpleName());
        return json(HttpStatus.CONFLICT,
                ApiError.of("Ændringen strider mod data, der allerede findes. Hent siden igen og prøv igen."));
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

    /** Databasens fejlkode (fx 40P01 for deadlock) fra den inderste SQLException, eller "ukendt". */
    static String sqlState(Throwable e) {
        String state = null;
        for (Throwable t = e; t != null && t.getCause() != t; t = t.getCause()) {
            if (t instanceof SQLException sql && sql.getSQLState() != null) {
                state = sql.getSQLState();
            }
        }
        return state == null ? "ukendt" : state;
    }

    private static ResponseEntity<ApiError> json(HttpStatus status, ApiError error) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(error);
    }

    private static ApiError withField(String message, String field) {
        return field == null ? ApiError.of(message) : new ApiError(message, Map.of(field, message));
    }
}
