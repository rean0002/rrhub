package dk.rrhub.core.dto;

/** Svaret på GET /api/me. Indeholder bevidst hverken e-mail eller Clerk-id. */
public record MeResponse(String initials, String householdName, short defaultPersons) {
}
