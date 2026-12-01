package at.beatbase.core;

import java.util.Arrays;

/** Die drei Datenbank-Varianten, die verglichen werden. */
public enum Variant {
    RELATIONAL("rel", "Relational (PostgreSQL)"),
    MONGO_EMBEDDED("mongo", "Mongo embedded"),
    MONGO_REFERENCING("mongo-ref", "Mongo referencing");

    private final String key;
    private final String label;

    Variant(String key, String label) {
        this.key = key;
        this.label = label;
    }

    public String key() { return key; }

    public String label() { return label; }

    public static Variant fromKey(String key) {
        String k = key.trim().toLowerCase();
        return Arrays.stream(values())
                .filter(v -> v.key.equals(k) || v.name().equalsIgnoreCase(k)
                        || (k.equals("relational") && v == RELATIONAL)
                        || (k.equals("mongo-embedded") && v == MONGO_EMBEDDED)
                        || (k.equals("mongo-referencing") && v == MONGO_REFERENCING))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unbekannte Variante: " + key
                        + " (erlaubt: rel, mongo, mongo-ref)"));
    }
}
