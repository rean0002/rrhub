package dk.rrhub.madplan.model;

/** En linjes afkrydsning. Samme værdier som CHECK på shopping_list_line.status i schema.sql. */
public enum LineStatus {
    /** Skal købes. */
    OPEN,
    /** Har vi derhjemme. */
    HAVE,
    /** Købt. */
    BOUGHT
}
