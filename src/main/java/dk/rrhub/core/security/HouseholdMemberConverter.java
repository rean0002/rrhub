package dk.rrhub.core.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Collection;
import java.util.List;

/**
 * Oversætter Clerks token til Spring Securitys roller.
 *
 * Står brugerens Clerk-id (tokenets "sub") på husstandens medlemsliste (HOUSEHOLD_MEMBERS), får brugeren
 * rollen MEMBER. Alle andre (fx hvis nogen alligevel får en konto i Clerk) er logget ind, men får 403 på API'et.
 */
public class HouseholdMemberConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final HouseholdMembers members;

    public HouseholdMemberConverter(HouseholdMembers members) {
        this.members = members;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        return new JwtAuthenticationToken(jwt, authorities(jwt), jwt.getSubject());
    }

    /** Rollerne for et token: ROLE_MEMBER for medlemmer, ellers ingen. */
    public Collection<GrantedAuthority> authorities(Jwt jwt) {
        return members.isMember(jwt.getSubject())
                ? List.of(new SimpleGrantedAuthority("ROLE_MEMBER"))
                : List.of();
    }
}
