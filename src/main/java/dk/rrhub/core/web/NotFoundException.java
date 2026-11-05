package dk.rrhub.core.web;

/** Giver 404. Bruges også, når et id findes, men tilhører en anden husstand. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
