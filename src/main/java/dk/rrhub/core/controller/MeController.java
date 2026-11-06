package dk.rrhub.core.controller;

import dk.rrhub.core.dto.MeResponse;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Oplysninger om det indloggede medlem. Forsiden kalder den først for at se, om man har adgang. */
@RestController
public class MeController {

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
