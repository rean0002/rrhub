package dk.rrhub.core.exception;

/** Giver 415, fx en fil, der ikke er en JPEG, som serveren kan læse. Beskeden vises for brugeren. */
public class UnsupportedFormatException extends RuntimeException {

    public UnsupportedFormatException(String message) {
        super(message);
    }

    public UnsupportedFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
