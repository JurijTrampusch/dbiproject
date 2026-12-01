package at.beatbase.relational;

import at.beatbase.core.Dtos;
import at.beatbase.core.Dtos.ArtistRanking;
import at.beatbase.core.Dtos.CreatePlaylistRequest;
import at.beatbase.core.Dtos.PlaylistDetail;
import at.beatbase.core.Dtos.PlaylistSummary;
import at.beatbase.core.Dtos.TrackCandidate;
import at.beatbase.core.Dtos.UpdatePlaylistRequest;
import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.SeedData;
import at.beatbase.core.Variant;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Relationale Implementierung (PostgreSQL + Spring Data JPA / Hibernate). */
@Repository
@Transactional(readOnly = true)
public class JpaPlaylistRepository implements PlaylistBenchmarkRepository {

    private final PlaylistRepository playlists;
    private final ArtistRepository artists;
    private final AppUserRepository users;
    private final RelationalSeeder seeder;
    private final JdbcTemplate jdbc;

    @PersistenceContext
    private EntityManager em;

    /** Strategie für {@link #seed(SeedData)}; der Benchmark misst zusätzlich auch JDBC. */
    private volatile RelationalSeeder.Strategy seedStrategy = RelationalSeeder.Strategy.JPA;

    public JpaPlaylistRepository(PlaylistRepository playlists, ArtistRepository artists, AppUserRepository users,
                                 RelationalSeeder seeder, JdbcTemplate jdbc) {
        this.playlists = playlists;
        this.artists = artists;
        this.users = users;
        this.seeder = seeder;
        this.jdbc = jdbc;
    }

    @Override
    public Variant variant() {
        return Variant.RELATIONAL;
    }

    public void setSeedStrategy(RelationalSeeder.Strategy strategy) {
        this.seedStrategy = strategy;
    }

    // ------------------------------------------------------------------ Verwaltung

    @Override
    @Transactional
    public void clear() {
        seeder.truncate();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public void seed(SeedData data) {
        seeder.seed(data, seedStrategy);
    }

    @Override
    public long count() {
        return playlists.count();
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public void ping() {
        jdbc.queryForObject("SELECT 1", Integer.class);
    }

    @Override
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public void prepareForReads() {
        jdbc.execute("ANALYZE");
    }

    // ------------------------------------------------------------------ Finds

    @Override
    public List<PlaylistDetail> findAll() {
        return playlists.findAllWithDetails().stream().map(JpaPlaylistRepository::toDetail).toList();
    }

    /** Absichtlich mit N+1-Problem: zeigt, was ohne JOIN FETCH passiert. */
    public List<PlaylistDetail> findAllNaive() {
        return playlists.findAllNaive().stream().map(JpaPlaylistRepository::toDetail).toList();
    }

    @Override
    public List<PlaylistDetail> findPublicByCountry(String country) {
        return playlists.findPublicByCountryWithDetails(country).stream().map(JpaPlaylistRepository::toDetail).toList();
    }

    @Override
    public List<PlaylistSummary> findSummaries(String country) {
        return playlists.findSummaries(country).stream().map(JpaPlaylistRepository::toSummary).toList();
    }

    @Override
    public List<PlaylistSummary> findSummariesSortedByDuration(String country) {
        return playlists.findSummariesSortedByDuration(country).stream().map(JpaPlaylistRepository::toSummary).toList();
    }

    // ------------------------------------------------------------------ Updates / Delete

    @Override
    @Transactional
    public long updateDescriptionByOwner(String username, String description) {
        return playlists.updateDescriptionByOwner(username, description);
    }

    @Override
    @Transactional
    public long setPublicForAll(boolean value) {
        return playlists.setPublicForAll(value);
    }

    @Override
    @Transactional
    public long renameArtist(String oldName, String newName) {
        return artists.rename(oldName, newName);
    }

    @Override
    @Transactional
    public long deleteWithFewerTracksThan(int minTracks) {
        return playlists.deleteWithFewerTracksThan(minTracks);
    }

    // ------------------------------------------------------------------ Bonus: Aggregation

    /**
     * SQL-Gegenstück zur Mongo-Aggregation: 4 JOINs + GROUP BY + Window-Funktion für „Top N pro Land“.
     * COLLATE "C" sortiert Namen binär wie MongoDB, damit beide bei Gleichstand dieselbe Reihenfolge liefern.
     */
    @Override
    public List<ArtistRanking> topArtistsByCountry(int limit) {
        String sql = """
                SELECT country, artist_name, cnt FROM (
                    SELECT u.country, a.name AS artist_name, count(*) AS cnt,
                           ROW_NUMBER() OVER (PARTITION BY u.country
                                              ORDER BY count(*) DESC, a.name COLLATE "C" ASC) AS rn
                    FROM playlist p
                    JOIN app_user u        ON u.id = p.owner_id
                    JOIN playlist_track pt ON pt.playlist_id = p.id
                    JOIN track t           ON t.id = pt.track_id
                    JOIN artist a          ON a.id = t.artist_id
                    WHERE p.is_public
                    GROUP BY u.country, a.name
                ) ranked
                WHERE rn <= ?
                ORDER BY country, cnt DESC, artist_name COLLATE "C"
                """;
        return jdbc.query(sql, (rs, i) -> new ArtistRanking(rs.getString(1), rs.getString(2), rs.getLong(3)), limit);
    }

    // ------------------------------------------------------------------ CRUD

    @Override
    public List<PlaylistSummary> findPage(String country, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size);
        var views = (country == null || country.isBlank())
                ? playlists.findSummaryPage(pageable)
                : playlists.findSummaryPageByCountry(country, pageable);
        return views.stream().map(JpaPlaylistRepository::toSummary).toList();
    }

    @Override
    public Optional<PlaylistDetail> findById(String id) {
        return parseId(id).flatMap(playlists::findByIdWithDetails).map(JpaPlaylistRepository::toDetail);
    }

    @Override
    @Transactional
    public PlaylistDetail create(CreatePlaylistRequest request) {
        List<String> trackIds = findTrackCandidates(null, 0, 9999, Math.max(1, request.randomTrackCount()))
                .stream().map(TrackCandidate::trackId).toList();
        return createWithTracks(request.name(), request.description(), request.isPublic(),
                request.ownerUsername(), trackIds);
    }

    @Override
    @Transactional
    public PlaylistDetail createWithTracks(String name, String description, boolean isPublic,
                                           String ownerUsername, List<String> trackIds) {
        AppUser owner = users.findByUsername(ownerUsername)
                .orElseThrow(() -> new IllegalArgumentException("Unbekannter User: " + ownerUsername));
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        Playlist playlist = new Playlist(name, description, isPublic, now, owner);
        em.persist(playlist);
        int position = 1;
        for (String trackId : trackIds) {
            playlist.addTrack(em.getReference(Track.class, Long.parseLong(trackId)), position++, now);
        }
        em.flush();
        em.clear();
        return findById(String.valueOf(playlist.getId())).orElseThrow();
    }

    @Override
    @Transactional
    public Optional<PlaylistDetail> update(String id, UpdatePlaylistRequest request) {
        Optional<Playlist> found = parseId(id).flatMap(playlists::findById);
        found.ifPresent(p -> {
            if (request.name() != null) p.setName(request.name());
            if (request.description() != null) p.setDescription(request.description());
            if (request.isPublic() != null) p.setPublic(request.isPublic());
        });
        if (found.isEmpty()) {
            return Optional.empty();
        }
        em.flush();
        em.clear();
        return findById(id);
    }

    @Override
    @Transactional
    public boolean deleteById(String id) {
        return parseId(id).map(pid -> jdbc.update("DELETE FROM playlist WHERE id = ?", pid) > 0).orElse(false);
    }

    // ------------------------------------------------------------------ Smart Playlist

    @Override
    public List<TrackCandidate> findTrackCandidates(String genre, int fromYear, int toYear, int limit) {
        boolean byGenre = genre != null && !genre.isBlank();
        String sql = """
                SELECT t.id, t.title, t.duration_sec, t.release_year, a.name, a.genre
                FROM track t JOIN artist a ON a.id = t.artist_id
                WHERE t.release_year BETWEEN ? AND ?
                """ + (byGenre ? " AND a.genre = ? " : "") + " ORDER BY random() LIMIT ?";
        Object[] args = byGenre
                ? new Object[]{fromYear, toYear, genre, limit}
                : new Object[]{fromYear, toYear, limit};
        return jdbc.query(sql, (rs, i) -> new TrackCandidate(String.valueOf(rs.getLong(1)), rs.getString(2),
                rs.getInt(3), rs.getInt(4), rs.getString(5), rs.getString(6)), args);
    }

    @Override
    public List<String> genres() {
        return jdbc.queryForList("SELECT DISTINCT genre FROM artist ORDER BY genre", String.class);
    }

    // ------------------------------------------------------------------ Mapping

    static PlaylistDetail toDetail(Playlist p) {
        AppUser owner = p.getOwner();
        List<Dtos.TrackEntry> entries = new ArrayList<>(p.getTracks().size());
        int total = 0;
        for (PlaylistTrack pt : p.getTracks()) {
            Track t = pt.getTrack();
            Artist a = t.getArtist();
            total += t.getDurationSec();
            entries.add(new Dtos.TrackEntry(pt.getPosition(), String.valueOf(t.getId()), t.getTitle(),
                    t.getDurationSec(), t.getReleaseYear(),
                    new Dtos.Artist(String.valueOf(a.getId()), a.getName(), a.getGenre()), pt.getAddedAt()));
        }
        entries.sort(Comparator.comparingInt(Dtos.TrackEntry::position));
        return new PlaylistDetail(String.valueOf(p.getId()), p.getName(), p.getDescription(), p.isPublic(),
                p.getCreatedAt(), new Dtos.Owner(String.valueOf(owner.getId()), owner.getUsername(), owner.getCountry()),
                entries.size(), total, entries);
    }

    private static PlaylistSummary toSummary(PlaylistRepository.SummaryView v) {
        return new PlaylistSummary(String.valueOf(v.getId()), v.getName(), v.getOwnerUsername(),
                v.getTrackCount().intValue(), v.getTotalDurationSec().intValue());
    }

    private static Optional<Long> parseId(String id) {
        try {
            return Optional.of(Long.parseLong(id));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
