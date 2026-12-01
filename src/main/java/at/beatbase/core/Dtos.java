package at.beatbase.core;

import java.time.Instant;
import java.util.List;

/**
 * Gemeinsame DTOs, die ALLE Varianten zurückliefern. Damit messen die Benchmarks bei jeder
 * Variante dieselbe Arbeit: DB lesen und in genau diese Objekte materialisieren.
 */
public final class Dtos {

    private Dtos() { }

    /** Vollständige Playlist-Detailseite (das, was das Frontend anzeigt). */
    public record PlaylistDetail(String id, String name, String description, boolean isPublic,
                                 Instant createdAt, Owner owner, int trackCount, int totalDurationSec,
                                 List<TrackEntry> tracks) { }

    public record Owner(String id, String username, String country) { }

    public record TrackEntry(int position, String trackId, String title, int durationSec, int releaseYear,
                             Artist artist, Instant addedAt) { }

    public record Artist(String id, String name, String genre) { }

    /** Projektion für Find c) und d): nur Name, Owner-Username, TrackCount (+ Gesamtdauer zum Sortieren). */
    public record PlaylistSummary(String id, String name, String ownerUsername, int trackCount, int totalDurationSec) { }

    /** Ergebnis der Bonus-Aggregation „Top-Künstler pro Land“. */
    public record ArtistRanking(String country, String artistName, long occurrences) { }

    /** Eingabe für das Anlegen einer Playlist über die REST-API bzw. das Frontend. */
    public record CreatePlaylistRequest(String name, String description, boolean isPublic,
                                        String ownerUsername, int randomTrackCount) { }

    /** Eingabe für das Ändern einer Playlist über die REST-API bzw. das Frontend. */
    public record UpdatePlaylistRequest(String name, String description, Boolean isPublic) { }

    /** Kandidat für den Smart Playlist Generator. */
    public record TrackCandidate(String trackId, String title, int durationSec, int releaseYear,
                                 String artistName, String genre) { }
}
