package dk.rrhub.core.security;

import dk.rrhub.core.security.HouseholdMembers.Member;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Aflæsning af HOUSEHOLD_MEMBERS. Id'erne er opdigtede. */
class HouseholdMembersTest {

    @Test
    void etMedlem() {
        assertEquals(List.of(new Member("user_test1", "A")), HouseholdMembers.parse("user_test1:A"));
    }

    @Test
    void flereMedlemmerMedMellemrumOgKommaTilSidst() {
        assertEquals(List.of(new Member("user_test1", "A"), new Member("user_test2", "Bø")),
                HouseholdMembers.parse("  user_test1 : A ,user_test2:Bø, "));
    }

    @Test
    void tomListeErTilladt() {
        assertTrue(HouseholdMembers.parse("").isEmpty());
        assertTrue(HouseholdMembers.parse("   ").isEmpty());
        assertTrue(HouseholdMembers.parse(null).isEmpty());
        assertTrue(new HouseholdMembers("").all().isEmpty());
    }

    @Test
    void ugyldigeMedlemmerGiverTydeligFejl() {
        for (String value : List.of("user_test1", "user_test1:A:B", "user_test1:", ":A", "bruger:A",
                "user_test1:ABCD", "user_test1:A1", "user_te st:A", "user_test1:A,user_test2")) {
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> HouseholdMembers.parse(value), value);
            assertTrue(e.getMessage().startsWith("HOUSEHOLD_MEMBERS er ugyldig: medlem nr. "), e.getMessage());
        }
    }

    @Test
    void fejlbeskedenNævnerNummeretMenIkkeId() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> HouseholdMembers.parse("user_test1:A,user_hemmelig:"));
        assertTrue(e.getMessage().contains("nr. 2"));
        assertFalse(e.getMessage().contains("user_hemmelig"));
    }

    @Test
    void sammeIdEllerInitialerToGangeAfvises() {
        assertThrows(IllegalStateException.class, () -> HouseholdMembers.parse("user_test1:A,user_test1:B"));
        assertThrows(IllegalStateException.class, () -> HouseholdMembers.parse("user_test1:A,user_test2:a"));
    }

    @Test
    void isMemberTjekkerPræcistId() {
        HouseholdMembers members = new HouseholdMembers("user_test1:A");
        assertTrue(members.isMember("user_test1"));
        assertFalse(members.isMember("user_test2"));
        assertFalse(members.isMember("USER_TEST1"));
        assertFalse(members.isMember(null));
    }
}
