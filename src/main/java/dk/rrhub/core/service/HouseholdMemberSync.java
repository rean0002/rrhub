package dk.rrhub.core.service;

import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.repository.AppUserRepository;
import dk.rrhub.core.repository.HouseholdRepository;
import dk.rrhub.core.security.HouseholdMembers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lægger husstandens medlemmer fra HOUSEHOLD_MEMBERS ind i app_user ved hver opstart.
 *
 * Kan køres igen og igen: findes medlemmet, opdateres kun initialerne. Et medlem, der er fjernet fra listen,
 * bliver stående i tabellen (andre data kan pege på det), men har ikke længere adgang (se HouseholdMembers).
 */
@Component
public class HouseholdMemberSync implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(HouseholdMemberSync.class);

    private final HouseholdMembers members;
    private final HouseholdRepository households;
    private final AppUserRepository users;

    public HouseholdMemberSync(HouseholdMembers members, HouseholdRepository households, AppUserRepository users) {
        this.members = members;
        this.households = households;
        this.users = users;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (members.all().isEmpty()) {
            return;
        }
        Household household = households.findFirstByOrderByIdAsc()
                .orElseThrow(() -> new IllegalStateException("Tabellen household er tom. Kør database/schema.sql."));

        int created = 0;
        for (HouseholdMembers.Member member : members.all()) {
            AppUser user = users.findByClerkUserId(member.clerkUserId()).orElse(null);
            if (user == null) {
                users.save(new AppUser(household, member.clerkUserId(), member.initials()));
                created++;
            } else {
                user.changeInitials(member.initials());
            }
        }
        log.info("Husstandens medlemmer er synkroniseret ({} nye)", created);
    }
}
