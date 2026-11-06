package dk.rrhub.core.exception;

/** Giver 400 for input, som Bean Validation ikke kan tjekke alene (fx en afdeling fra en anden husstand). */
public class InvalidInputException extends RuntimeException {

    private final String field;

    public InvalidInputException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
