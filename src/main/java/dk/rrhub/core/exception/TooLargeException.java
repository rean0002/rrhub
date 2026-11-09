package dk.rrhub.core.exception;

/** Giver 413, fx et billede over 1 MB. Beskeden vises for brugeren. */
public class TooLargeException extends RuntimeException {

    public TooLargeException(String message) {
        super(message);
    }
}
