package at.beatbase.relational;

import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Skalierbarer Seeder für PostgreSQL (10 bis 100.000 Playlists) mit zwei Strategien:
 * <ul>
 *   <li><b>JPA</b>: {@code em.persist()} mit Hibernate-Batching
 *       ({@code hibernate.jdbc.batch_size=1000}, {@code order_inserts=true}, SEQUENCE-IDs).
 *       Alle 1.000 Datensätze {@code flush()} + {@code clear()}, damit der Persistence Context
 *       nicht wächst (Speicher, Dirty-Checking-Kosten).</li>
 *   <li><b>JDBC</b>: {@code JdbcTemplate.batchUpdate} ohne ORM-Overhead.</li>
 * </ul>
 */
@Component
public class RelationalSeeder {

    public enum Strategy { JPA, JDBC }

    static final int BATCH_SIZE = 1000;
    private static final Logger log = LoggerFactory.getLogger(RelationalSeeder.class);

    @PersistenceContext
    private EntityManager em;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public RelationalSeeder(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** Erzeugt deterministische Daten (Seed 42) und schreibt sie per JPA. */
    public SeedData seed(int playlistCount) {
        SeedData data = SeedDataGenerator.generate(playlistCount);
        seed(data, Strategy.JPA);
        return data;
    }

    public void seed(SeedData data, Strategy strategy) {
        long start = System.nanoTime();
        switch (strategy) {
            case JPA -> tx.executeWithoutResult(s -> seedWithJpa(data));
            case JDBC -> tx.executeWithoutResult(s -> seedWithJdbc(data));
        }
        log.debug("Relational seed ({}) {} in {} ms", strategy, data, (System.nanoTime() - start) / 1_000_000);
    }

    public void truncate() {
        jdbc.execute("TRUNCATE TABLE playlist_track, playlist, track, artist, app_user");
    }

    // ======================================================================= JPA

    private void seedWithJpa(SeedData data) {
        long[] userIds = new long[data.users().size()];
        int i = 0;
        for (SeedData.User u : data.users()) {
            AppUser user = new AppUser(u.username(), u.email(), u.country(), u.createdAt());
            em.persist(user);                       // ID kommt sofort aus dem vorab geholten Sequence-Block
            userIds[i++] = user.getId();
            flushAndClearEvery(i);
        }
        flushAndClear();

        long[] artistIds = new long[data.artists().size()];
        i = 0;
        for (SeedData.Artist a : data.artists()) {
            Artist artist = new Artist(a.name(), a.genre(), a.country());
            em.persist(artist);
            artistIds[i++] = artist.getId();
            flushAndClearEvery(i);
        }
        flushAndClear();

        long[] trackIds = new long[data.tracks().size()];
        i = 0;
        for (SeedData.Track t : data.tracks()) {
            // getReference erzeugt nur einen Proxy, ohne SELECT auf den Artist
            Artist artistRef = em.getReference(Artist.class, artistIds[(int) t.artistId() - 1]);
            Track track = new Track(t.title(), t.durationSec(), t.releaseYear(), artistRef);
            em.persist(track);
            trackIds[i++] = track.getId();
            flushAndClearEvery(i);
        }
        flushAndClear();

        i = 0;
        for (SeedData.Playlist p : data.playlists()) {
            AppUser ownerRef = em.getReference(AppUser.class, userIds[(int) p.ownerId() - 1]);
            Playlist playlist = new Playlist(p.name(), p.description(), p.isPublic(), p.createdAt(), ownerRef);
            em.persist(playlist);
            for (SeedData.PlaylistTrack pt : p.tracks()) {
                Track trackRef = em.getReference(Track.class, trackIds[(int) pt.trackId() - 1]);
                playlist.addTrack(trackRef, pt.position(), pt.addedAt());   // Cascade beim Flush
            }
            flushAndClearEvery(++i);
        }
        flushAndClear();
    }

    private void flushAndClearEvery(int count) {
        if (count % BATCH_SIZE == 0) {
            flushAndClear();
        }
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    // ======================================================================= JDBC

    private void seedWithJdbc(SeedData data) {
        long phaseStart = System.nanoTime();
        long[] userIds = allocateIds("app_user_seq", data.users().size());
        long[] artistIds = allocateIds("artist_seq", data.artists().size());
        long[] trackIds = allocateIds("track_seq", data.tracks().size());
        long[] playlistIds = allocateIds("playlist_seq", data.playlists().size());
        phaseStart = logPhase("IDs", phaseStart);

        batch("INSERT INTO app_user (id, username, email, country, created_at) VALUES (?,?,?,?,?)",
                data.users(), (ps, u) -> {
                    ps.setLong(1, userIds[(int) u.id() - 1]);
                    ps.setString(2, u.username());
                    ps.setString(3, u.email());
                    ps.setString(4, u.country());
                    ps.setObject(5, odt(u.createdAt()));
                });
        batch("INSERT INTO artist (id, name, genre, country) VALUES (?,?,?,?)",
                data.artists(), (ps, a) -> {
                    ps.setLong(1, artistIds[(int) a.id() - 1]);
                    ps.setString(2, a.name());
                    ps.setString(3, a.genre());
                    ps.setString(4, a.country());
                });
        batch("INSERT INTO track (id, title, duration_sec, release_year, artist_id) VALUES (?,?,?,?,?)",
                data.tracks(), (ps, t) -> {
                    ps.setLong(1, trackIds[(int) t.id() - 1]);
                    ps.setString(2, t.title());
                    ps.setInt(3, t.durationSec());
                    ps.setInt(4, t.releaseYear());
                    ps.setLong(5, artistIds[(int) t.artistId() - 1]);
                });
        batch("INSERT INTO playlist (id, name, description, is_public, created_at, owner_id) VALUES (?,?,?,?,?,?)",
                data.playlists(), (ps, p) -> {
                    ps.setLong(1, playlistIds[(int) p.id() - 1]);
                    ps.setString(2, p.name());
                    ps.setString(3, p.description());
                    ps.setBoolean(4, p.isPublic());
                    ps.setObject(5, odt(p.createdAt()));
                    ps.setLong(6, userIds[(int) p.ownerId() - 1]);
                });
        phaseStart = logPhase("users+artists+tracks+playlists", phaseStart);

        List<long[]> rows = new ArrayList<>(BATCH_SIZE);   // {playlistIdx, trackIdx, position, addedAtMillis}
        for (SeedData.Playlist p : data.playlists()) {
            for (SeedData.PlaylistTrack pt : p.tracks()) {
                rows.add(new long[]{playlistIds[(int) p.id() - 1], trackIds[(int) pt.trackId() - 1],
                        pt.position(), pt.addedAt().toEpochMilli()});
                if (rows.size() == BATCH_SIZE) {
                    insertPlaylistTracks(rows);
                    rows.clear();
                }
            }
        }
        insertPlaylistTracks(rows);
        logPhase("playlist_track", phaseStart);
    }

    private static long logPhase(String phase, long start) {
        log.debug("  JDBC-Phase {}: {} ms", phase, (System.nanoTime() - start) / 1_000_000);
        return System.nanoTime();
    }

    private void insertPlaylistTracks(List<long[]> rows) {
        if (rows.isEmpty()) {
            return;
        }
        jdbc.batchUpdate("INSERT INTO playlist_track (playlist_id, track_id, position, added_at) VALUES (?,?,?,?)",
                rows, rows.size(), (ps, r) -> {
                    ps.setLong(1, r[0]);
                    ps.setLong(2, r[1]);
                    ps.setInt(3, (int) r[2]);
                    ps.setObject(4, odt(Instant.ofEpochMilli(r[3])));
                });
    }

    private <T> void batch(String sql, List<T> items, Setter<T> setter) {
        for (int from = 0; from < items.size(); from += BATCH_SIZE) {
            List<T> chunk = items.subList(from, Math.min(items.size(), from + BATCH_SIZE));
            jdbc.batchUpdate(sql, chunk, chunk.size(), setter::set);
        }
    }

    /**
     * Holt ID-Blöcke aus derselben Sequence wie Hibernate (pooled-lo: nextval = v reserviert v..v+999).
     * So kollidieren JDBC- und JPA-IDs nie.
     */
    long[] allocateIds(String sequence, int count) {
        int blocks = (count + BATCH_SIZE - 1) / BATCH_SIZE;
        List<Long> starts = jdbc.queryForList(
                "SELECT nextval('" + sequence + "') FROM generate_series(1, ?)", Long.class, blocks);
        long[] ids = new long[count];
        for (int i = 0; i < count; i++) {
            ids[i] = starts.get(i / BATCH_SIZE) + (i % BATCH_SIZE);
        }
        return ids;
    }

    private static OffsetDateTime odt(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    @FunctionalInterface
    private interface Setter<T> {
        void set(PreparedStatement ps, T item) throws SQLException;
    }
}
