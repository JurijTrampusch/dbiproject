package at.beatbase.core;

import at.beatbase.core.Dtos.ArtistRanking;
import at.beatbase.core.Dtos.CreatePlaylistRequest;
import at.beatbase.core.Dtos.PlaylistDetail;
import at.beatbase.core.Dtos.PlaylistSummary;
import at.beatbase.core.Dtos.TrackCandidate;
import at.beatbase.core.Dtos.UpdatePlaylistRequest;

import java.util.List;
import java.util.Optional;

/**
 * Gemeinsames Interface für alle Datenbank-Varianten. Benchmarks, Tests, REST-API und
 * Frontend arbeiten nur mit diesem Interface. So laufen alle Varianten mit exakt demselben Code.
 */
public interface PlaylistBenchmarkRepository {

    Variant variant();

    // ---------- Verwaltung ----------

    /** Löscht alle Daten (nicht Teil der Zeitmessung). */
    void clear();

    /** Write-Benchmark: schreibt die kompletten Seed-Daten per Bulk-Insert. */
    void seed(SeedData data);

    long count();

    /** Minimaler Round-Trip zur Datenbank (SELECT 1 bzw. {ping: 1}), zeigt die reine Netzwerklatenz. */
    void ping();

    /**
     * Wird nach dem Seeden aufgerufen, nicht gemessen. PostgreSQL braucht nach einem Bulk-Insert
     * aktuelle Statistiken (ANALYZE), sonst wählt der Query-Planer schlechte Pläne.
     */
    default void prepareForReads() { }

    // ---------- 4 Finds ----------

    /** a) Ohne Filter: alle Playlists vollständig (inkl. Owner, Tracks und Artists). */
    List<PlaylistDetail> findAll();

    /** b) Mit Filter: alle öffentlichen Playlists von Usern aus {@code country}. */
    List<PlaylistDetail> findPublicByCountry(String country);

    /** c) Filter + Projektion: nur Name, Owner-Username, TrackCount (+ Dauer). */
    List<PlaylistSummary> findSummaries(String country);

    /** d) Filter + Projektion + Sortierung nach Gesamtdauer absteigend. */
    List<PlaylistSummary> findSummariesSortedByDuration(String country);

    // ---------- Updates ----------

    /** Update mit Filter: Beschreibung aller Playlists eines Owners ändern. */
    long updateDescriptionByOwner(String username, String description);

    /** Update ohne Filter: isPublic bei allen Playlists setzen. */
    long setPublicForAll(boolean value);

    /** Zusatz: Künstler umbenennen (im Embedded-Modell teuer, weil der Name redundant gespeichert ist). */
    long renameArtist(String oldName, String newName);

    // ---------- Delete ----------

    /** Delete mit Filter: alle Playlists mit weniger als {@code minTracks} Tracks. */
    long deleteWithFewerTracksThan(int minTracks);

    // ---------- Bonus: Aggregation ----------

    /** Top-N-Künstler nach Vorkommen in öffentlichen Playlists, pro Land des Owners. */
    List<ArtistRanking> topArtistsByCountry(int limit);

    // ---------- CRUD für REST-API / Frontend ----------

    List<PlaylistSummary> findPage(String country, int page, int size);

    Optional<PlaylistDetail> findById(String id);

    PlaylistDetail create(CreatePlaylistRequest request);

    Optional<PlaylistDetail> update(String id, UpdatePlaylistRequest request);

    boolean deleteById(String id);

    // ---------- Bonus: Smart Playlist Generator ----------

    /** Zufällige, eindeutige Tracks (optional gefiltert nach Genre und Jahrbereich). */
    List<TrackCandidate> findTrackCandidates(String genre, int fromYear, int toYear, int limit);

    PlaylistDetail createWithTracks(String name, String description, boolean isPublic,
                                    String ownerUsername, List<String> trackIds);

    List<String> genres();
}
