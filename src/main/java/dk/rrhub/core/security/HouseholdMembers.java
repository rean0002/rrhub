package dk.rrhub.core.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Husstandens medlemmer fra miljøvariablen HOUSEHOLD_MEMBERS, fx "user_xxx:A,user_yyy:B".
 *
 * Listen afgør, hvem der har adgang. Tabellen app_user holder kun initialerne og bruges til at knytte
 * data til et medlem. Fjernes en bruger fra listen, mister brugeren adgang ved næste opstart, men
 * rækken i app_user bliver stående (andre data kan pege på den).
 *
 * En ugyldig liste stopper opstarten med en tydelig fejl. En tom liste er tilladt, men så kan ingen logge ind.
 */
@Component
public class HouseholdMembers {

    private static final Logger log = LoggerFactory.getLogger(HouseholdMembers.class);

    // Clerks bruger-id'er ser ud som "user_" efterfulgt af bogstaver og tal
    private static final Pattern CLERK_USER_ID = Pattern.compile("user_[A-Za-z0-9]{1,59}");
    // 1-3 bogstaver (æ, ø og å er tilladt)
    private static final Pattern INITIALS = Pattern.compile("\\p{L}{1,3}");

    /** Et medlem: Clerk-bruger-id og initialer, fx "Købt af B". */
    public record Member(String clerkUserId, String initials) {
    }

    private final List<Member> members;

    public HouseholdMembers(@Value("${rrhub.household-members:}") String householdMembers) {
        this.members = parse(householdMembers);
        if (members.isEmpty()) {
            log.warn("HOUSEHOLD_MEMBERS er tom, så ingen kan logge ind");
        } else {
            log.info("Husstanden har {} medlem(mer) fra HOUSEHOLD_MEMBERS", members.size());
        }
    }

    public List<Member> all() {
        return members;
    }

    public boolean isMember(String clerkUserId) {
        return clerkUserId != null && members.stream().anyMatch(m -> m.clerkUserId().equals(clerkUserId));
    }

    /**
     * Læser "user_xxx:A, user_yyy:B". Mellemrum omkring id og initialer ignoreres, og tomme elementer
     * (fx et komma til sidst) springes over. Fejlbeskeden nævner medlemmets nummer, ikke selve id'et.
     *
     * @throws IllegalStateException hvis et medlem ikke har formen user_xxx:A, eller et id/initialer står to gange
     */
    static List<Member> parse(String value) {
        List<Member> result = new ArrayList<>();
        if (value == null || value.isBlank()) {
            return List.of();
        }
        Set<String> ids = new HashSet<>();
        Set<String> initials = new HashSet<>();
        String[] entries = value.split(",");
        for (int i = 0; i < entries.length; i++) {
            String entry = entries[i].trim();
            if (entry.isEmpty()) {
                continue;
            }
            int number = i + 1;
            String[] parts = entry.split(":", -1);
            if (parts.length != 2) {
                throw invalid(number, "skal have formen user_xxx:A (ét kolon)");
            }
            String id = parts[0].trim();
            String init = parts[1].trim();
            if (!CLERK_USER_ID.matcher(id).matches()) {
                throw invalid(number, "har ikke et gyldigt Clerk-bruger-id (user_ efterfulgt af bogstaver og tal)");
            }
            if (!INITIALS.matcher(init).matches()) {
                throw invalid(number, "skal have initialer på 1-3 bogstaver");
            }
            if (!ids.add(id)) {
                throw invalid(number, "har et bruger-id, der allerede står på listen");
            }
            if (!initials.add(init.toUpperCase())) {
                throw invalid(number, "har initialer, som et andet medlem allerede har");
            }
            result.add(new Member(id, init));
        }
        return List.copyOf(result);
    }

    private static IllegalStateException invalid(int number, String problem) {
        return new IllegalStateException("HOUSEHOLD_MEMBERS er ugyldig: medlem nr. " + number + " " + problem);
    }
}
