package dk.rrhub.madplan.model;

/**
 * Hvor en linje på indkøbslisten kommer fra. Samme værdier som CHECK på shopping_list_line.source i schema.sql.
 */
public enum LineSource {
    /** Beregnet ud fra ugeplanen. Flettes ved hver planændring og kan ikke slettes i hånden. */
    GENERATED,
    /** Tilføjet i hånden. Genberegningen rører den aldrig. */
    MANUAL
}
