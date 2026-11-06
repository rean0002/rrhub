package dk.rrhub.core.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.repository.AppUserRepository;
import dk.rrhub.core.security.HouseholdMembers;

/**
 * Hvem er logget ind, og hvilken husstand hører de til? Alle services bruger denne klasse til at finde
 * husstanden, så opslag altid filtreres på den (findByIdAndHouseholdId), og man aldrig kan hente
 * en anden husstands data ved at ændre et id i adressen.
 *
 * Brugeren findes ud fra Clerk-id'et (tokenets "sub"). SecurityConfig har allerede tjekket, at brugeren
 * står på medlemslisten (rollen MEMBER).
 */
@Component
public class CurrentHousehold {

    private final AppUserRepository users;
    private final HouseholdMembers members;

    public CurrentHousehold(AppUserRepository users, HouseholdMembers members) {
        this.users = users;
        this.members = members;
    }

    /** Det indloggede medlem, med husstanden hentet. Giver 403, hvis medlemmet ikke findes i app_user. */
    public AppUser currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken token)) {
            throw new AccessDeniedException("Ikke logget ind via Clerk");
        }
        String sub = token.getToken().getSubject();
        // Forsvar i dybden: tjek medlemslisten her også, så et fjernet medlem aldrig får data,
        // selv hvis et senere endpoint ved en fejl ikke kræver rollen MEMBER.
        if (!members.isMember(sub)) {
            throw new AccessDeniedException("Brugeren er ikke medlem af husstanden");
        }
        return users.findWithHouseholdByClerkUserId(sub)
                .orElseThrow(() -> new AccessDeniedException("Brugeren er ikke medlem af husstanden"));
    }

    /** Id på det indloggede medlems husstand. */
    public Integer householdId() {
        return currentUser().getHousehold().getId();
    }
}
