package dk.rrhub.core;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Midlertidige adgangsregler til trin 1: "lukket, medmindre andet er sagt".
 * Kun de statiske filer og GET /api/health må bruges. Resten af /api (og alt andet) afvises.
 *
 * TODO trin 2: genbrug ClerkConfig fra billetsystem (iss/azp-tjek via JWKS), slå
 * oauth2ResourceServer til, og kræv login og husstandsmedlemskab på /api/**.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        // Forsiden og dens filer
                        .requestMatchers("/", "/index.html", "/css/**", "/js/**", "/fonts/**", "/favicon.ico").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health").permitAll()
                        // Springs egen fejlside
                        .requestMatchers("/error").permitAll()
                        // Alt andet afvises, indtil login kommer i trin 2
                        .anyRequest().denyAll())

                // Serveren husker ikke, hvem der er logget ind (ingen session-cookie)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

                // CSRF-beskyttelse er ikke nødvendig: API'et skal bruge et token i en header (trin 2), ikke en cookie
                .csrf(AbstractHttpConfigurer::disable);

        return http.build();
    }
}
