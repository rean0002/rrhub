package dk.rrhub.core.controller;

import dk.rrhub.core.security.ClerkConfig;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Den offentlige Clerk-nøgle, som siderne skal bruge for at vise Clerks login. Kræver ikke login. */
@RestController
public class ClerkConfigController {

    private final ClerkConfig clerkConfig;

    public ClerkConfigController(ClerkConfig clerkConfig) {
        this.clerkConfig = clerkConfig;
    }

    /** GET /api/clerk-config: {"publishableKey": "pk_test_..."} (tom, hvis Clerk ikke er sat op). */
    @GetMapping("/api/clerk-config")
    public Map<String, String> clerkConfig() {
        return Map.of("publishableKey", clerkConfig.publishableKey());
    }
}
