package dk.rrhub.core.service;

import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.repository.AppUserRepository;
import dk.rrhub.core.security.HouseholdMembers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** CurrentHousehold må kun give husstanden til medlemmer på listen (forsvar i dybden). */
class CurrentHouseholdTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final HouseholdMembers members = new HouseholdMembers("user_medlem1:A");
    private final CurrentHousehold current = new CurrentHousehold(users, members);

    @AfterEach
    void ryd() {
        SecurityContextHolder.clearContext();
    }

    private static void logInd(String sub) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "RS256").subject(sub)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    @Test
    void medlemFårSinBruger() {
        AppUser user = mock(AppUser.class);
        when(users.findWithHouseholdByClerkUserId("user_medlem1")).thenReturn(Optional.of(user));
        logInd("user_medlem1");
        assertSame(user, current.currentUser());
    }

    @Test
    void udenJwtGiver403() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("x", "y"));
        assertThrows(AccessDeniedException.class, current::currentUser);
    }

    @Test
    void fjernetMedlemMedRækkeIDatabasenGiver403() {
        when(users.findWithHouseholdByClerkUserId("user_fjernet")).thenReturn(Optional.of(mock(AppUser.class)));
        logInd("user_fjernet");
        assertThrows(AccessDeniedException.class, current::currentUser);
        verify(users, never()).findWithHouseholdByClerkUserId("user_fjernet");
    }

    @Test
    void medlemUdenRækkeGiver403() {
        when(users.findWithHouseholdByClerkUserId("user_medlem1")).thenReturn(Optional.empty());
        logInd("user_medlem1");
        assertThrows(AccessDeniedException.class, current::currentUser);
    }
}
