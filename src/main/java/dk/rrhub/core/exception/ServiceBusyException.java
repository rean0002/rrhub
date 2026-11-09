package dk.rrhub.core.exception;

/** Giver 503 med Retry-After, fx når serveren allerede omkoder det højeste antal billeder på én gang. */
public class ServiceBusyException extends RuntimeException {

    public ServiceBusyException(String message) {
        super(message);
    }
}
