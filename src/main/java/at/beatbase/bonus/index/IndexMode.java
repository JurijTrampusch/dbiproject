package at.beatbase.bonus.index;

/** Bonus B5: welche Indizes auf {@code playlists} (Embedded-Modell) aktiv sind. */
public enum IndexMode {
    /** Nur der Standard-Index auf _id. */
    NONE,
    /** Einzel-Indizes auf owner.country, isPublic, totalDurationSec, trackCount, owner.username, tracks.artist.name. */
    SINGLE,
    /** SINGLE + zusammengesetzter Index {owner.country, isPublic, totalDurationSec} nach der ESR-Regel. */
    COMPOUND
}
