package dk.rrhub.core;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Oplysninger om det indloggede medlem. Forsiden kalder den først for at se, om man har adgang. */
@RestController
public class MeController {

    /** Svaret på GET /api/me. Indeholder bevidst hverken e-mail eller Clerk-id. */
    public record MeResponse(String initials, String householdName, short defaultPersons) {
    }

    private final CurrentHousehold currentHousehold;

    public MeController(CurrentHousehold currentHousehold) {
        this.currentHousehold = currentHousehold;
    }

    @GetMapping("/api/me")
    public MeResponse me() {
        AppUser user = currentHousehold.currentUser();
        Household household = user.getHousehold();
        return new MeResponse(user.getInitials(), household.getName(), household.getDefaultPersons());
    }
}
