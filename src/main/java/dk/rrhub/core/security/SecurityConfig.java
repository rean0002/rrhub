package dk.rrhub.core.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Adgangsreglerne for hele programmet.
 *
 * Princippet er "lukket, medmindre andet er sagt": vi skriver præcis, hvad besøgende må,
 * og alt andet afvises. API'et kræver et gyldigt token fra Clerk (se ClerkConfig) for en bruger,
 * der står på husstandens medlemsliste (se HouseholdMemberConverter).
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, HouseholdMembers members) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        // Sidernes HTML, CSS og JavaScript indeholder ingen data, så de må hentes uden login.
                        // Alle data hentes via /api, som kræver login.
                        .requestMatchers("/", "/index.html", "/login.html", "/varer.html",
                                "/opskrifter.html", "/opskrift.html", "/opskrift-formular.html", "/ugeplan.html",
                                "/indkoebsliste.html",
                                "/css/**", "/js/**", "/fonts/**", "/favicon.ico").permitAll()
                        // CSS og JS med byggets version i adressen (se StaticResourceConfig)
                        .requestMatchers("/v/*/css/**", "/v/*/js/**").permitAll()
                        // PWA-skallen (trin 12): manifest, ikoner, service worker og offline-siden. Ingen data.
                        .requestMatchers("/manifest.webmanifest", "/sw.js", "/offline.html", "/icons/**").permitAll()
                        // Det offentlige API
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/clerk-config").permitAll()
                        // Springs egen fejlside
                        .requestMatchers("/error").permitAll()
                        // Resten af API'et: kun husstandens medlemmer
                        .requestMatchers("/api/**").hasRole("MEMBER")
                        // Alt andet afvises
                        .anyRequest().denyAll())

                // Tjek Clerks token i "Authorization: Bearer ..." (uden gyldigt token: 401, ikke medlem: 403)
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(new HouseholdMemberConverter(members))))

                // Serveren husker ikke, hvem der er logget ind (ingen session-cookie). Hvert kald har sit eget token.
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // CSRF-beskyttelse er ikke nødvendig: API'et bruger et token i en header, som en anden
                // hjemmeside ikke kan få browseren til at sende med (i modsætning til en cookie).
                .csrf(AbstractHttpConfigurer::disable);

        return http.build();
    }
}
