package dk.rrhub.core.exception;

/** Giver 409, fx et navn der allerede findes. field (kan være null) er det felt, beskeden hører til. */
public class ConflictException extends RuntimeException {

    private final String field;

    public ConflictException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
