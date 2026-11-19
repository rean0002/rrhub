package dk.rrhub.madplan.model;

/** Slags ændring i dagens tilpasning (trin 7e). Samme værdier som CHECK på recipe_adjustment.kind i schema.sql. */
public enum AdjustmentKind {
    /** En linje i en "vælg selv"-gruppe er valgt. Kun det valgte i gruppen tæller. */
    CHOOSE,
    /** Linjen er fjernet i dag. */
    REMOVE,
    /** Ny mængde i linjens enhed, til et bestemt antal personer. */
    CHANGE,
    /** En ekstra linje, kun i dag. */
    ADD
}
