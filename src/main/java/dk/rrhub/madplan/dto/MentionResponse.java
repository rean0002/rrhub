package dk.rrhub.madplan.dto;

/**
 * Hvor trinteksten nævner en koblet ingrediens, så frontenden kan vise mængden med fed:
 * {@code text.substring(start, end)} (UTF-16-index som i JavaScript).
 */
public record MentionResponse(Integer ingredientId, int start, int end) {
}
