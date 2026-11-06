package dk.rrhub.core.service;

import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.repository.AppUserRepository;
import dk.rrhub.core.repository.HouseholdRepository;
import dk.rrhub.core.security.HouseholdMembers;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Medlemmer fra HOUSEHOLD_MEMBERS lægges i app_user ved opstart. Kræver ingen database; id'erne er opdigtede. */
class HouseholdMemberSyncTest {

    private final HouseholdRepository households = mock(HouseholdRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final Household household = new Household("Testhusstand");

    private HouseholdMemberSync sync(String members) {
        return new HouseholdMemberSync(new HouseholdMembers(members), households, users);
    }

    @Test
    void nytMedlemOprettesIHusstanden() {
        when(households.findFirstByOrderByIdAsc()).thenReturn(Optional.of(household));
        when(users.findByClerkUserId("user_test1")).thenReturn(Optional.empty());

        sync("user_test1:A").run(null);

        ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
        verify(users).save(saved.capture());
        assertEquals("user_test1", saved.getValue().getClerkUserId());
        assertEquals("A", saved.getValue().getInitials());
        assertEquals(household, saved.getValue().getHousehold());
    }

    @Test
    void eksisterendeMedlemFårNyeInitialerOgOprettesIkkeIgen() {
        AppUser existing = new AppUser(household, "user_test1", "A");
        when(households.findFirstByOrderByIdAsc()).thenReturn(Optional.of(household));
        when(users.findByClerkUserId("user_test1")).thenReturn(Optional.of(existing));

        sync("user_test1:AB").run(null);

        assertEquals("AB", existing.getInitials());
        verify(users, never()).save(any());
    }

    @Test
    void tomListeGørIngenting() {
        sync("").run(null);
        verifyNoInteractions(households, users);
    }

    @Test
    void udenHusstandStopperOpstarten() {
        when(households.findFirstByOrderByIdAsc()).thenReturn(Optional.empty());
        assertThrows(IllegalStateException.class, () -> sync("user_test1:A").run(null));
    }
}
