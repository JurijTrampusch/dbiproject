package at.beatbase.benchmark;

/** Alle gemessenen Operationen, in der Reihenfolge, in der sie im Report erscheinen. */
public enum Operation {
    PING("Ping (Round-Trip)", false),
    INSERT("Insert (Bulk)", false),
    INSERT_JDBC("Insert (JDBC-Batch, ohne ORM)", true),
    FIND_ALL("Find a) alle (vollständig)", false),
    FIND_ALL_NAIVE("Find a) alle – naiv mit N+1", true),
    FIND_FILTER("Find b) Filter (public, AT)", false),
    FIND_PROJECTION("Find c) Filter + Projektion", false),
    FIND_SORTED("Find d) Filter + Projektion + Sort", false),
    UPDATE_FILTER("Update mit Filter (Owner)", false),
    UPDATE_ALL("Update ohne Filter (isPublic)", false),
    UPDATE_RENAME_ARTIST("Update Künstler umbenennen", false),
    DELETE_FILTER("Delete mit Filter (trackCount < 8)", false),
    AGGREGATION("Aggregation Top-10 Künstler/Land", false);

    private final String label;
    private final boolean relationalOnly;

    Operation(String label, boolean relationalOnly) {
        this.label = label;
        this.relationalOnly = relationalOnly;
    }

    public String label() { return label; }

    public boolean relationalOnly() { return relationalOnly; }
}
