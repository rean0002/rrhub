package dk.rrhub.core.exception;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Giver 400 for input, som Bean Validation ikke kan tjekke alene (fx en afdeling fra en anden husstand).
 * Har enten ét felt ({@link #field()}) eller flere felter med hver sin besked ({@link #fields()}, se
 * {@link #ofFields}).
 */
public class InvalidInputException extends RuntimeException {

    private final String field;
    private final Map<String, String> fields;

    public InvalidInputException(String field, String message) {
        this(message, field, Map.of());
    }

    private InvalidInputException(String message, String field, Map<String, String> fields) {
        super(message);
        this.field = field;
        this.fields = fields;
    }

    /**
     * Flere felter, fx {@code ingredients[3].itemId}, i den rækkefølge de er lagt i {@code fields}.
     *
     * @param message den samlede besked, fx "Ret de markerede felter."
     */
    public static InvalidInputException ofFields(String message, Map<String, String> fields) {
        return new InvalidInputException(message, null, Collections.unmodifiableMap(new LinkedHashMap<>(fields)));
    }

    public String field() {
        return field;
    }

    /** Besked pr. felt i indsættelsesrækkefølge; tom, når fejlen kun har ét felt. */
    public Map<String, String> fields() {
        return fields;
    }
}
