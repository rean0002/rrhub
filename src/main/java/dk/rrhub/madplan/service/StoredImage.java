package dk.rrhub.madplan.service;

/**
 * Et gemt billede til {@code GET /api/recipes/{id}/image}.
 *
 * @param version samme værdi som opskriftens imageVersion (epoch-millisekunder)
 */
public record StoredImage(byte[] data, long version) {
}
