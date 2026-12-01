package at.beatbase.relational;

import org.hibernate.jpa.HibernateHints;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.QueryHint;

import java.util.List;
import java.util.Optional;

public interface PlaylistRepository extends JpaRepository<Playlist, Long> {

    /** Interface-Projektion: Hibernate liest nur diese Spalten und erzeugt KEINE Entities. */
    interface SummaryView {
        Long getId();

        String getName();

        String getOwnerUsername();

        Long getTrackCount();

        Long getTotalDurationSec();
    }

    // ---------- Find a) / b): JOIN FETCH statt N+1 ----------

    /**
     * Lädt Playlist, Owner, PlaylistTracks, Tracks und Artists in EINER SQL-Abfrage.
     * Ohne JOIN FETCH würde Hibernate beim Zugriff auf die LAZY-Beziehungen pro Playlist bzw.
     * pro Track eine eigene Abfrage absetzen (N+1-Problem).
     * READ_ONLY spart die Snapshot-Kopien für das Dirty-Checking.
     */
    @Query("""
            select distinct p from Playlist p
              join fetch p.owner o
              left join fetch p.tracks pt
              left join fetch pt.track t
              left join fetch t.artist a
            order by p.id
            """)
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<Playlist> findAllWithDetails();

    @Query("""
            select distinct p from Playlist p
              join fetch p.owner o
              left join fetch p.tracks pt
              left join fetch pt.track t
              left join fetch t.artist a
            where p.isPublic = true and o.country = :country
            order by p.id
            """)
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<Playlist> findPublicByCountryWithDetails(@Param("country") String country);

    @Query("""
            select distinct p from Playlist p
              join fetch p.owner o
              left join fetch p.tracks pt
              left join fetch pt.track t
              left join fetch t.artist a
            where p.id = :id
            """)
    Optional<Playlist> findByIdWithDetails(@Param("id") Long id);

    /** Absichtlich naiv: nur die Playlists, alles andere wird LAZY nachgeladen (N+1-Demo). */
    @Query("select p from Playlist p order by p.id")
    @QueryHints(@QueryHint(name = HibernateHints.HINT_READ_ONLY, value = "true"))
    List<Playlist> findAllNaive();

    // ---------- Find c) / d): Projektion ----------

    @Query("""
            select p.id as id, p.name as name, o.username as ownerUsername,
                   count(pt) as trackCount, coalesce(sum(t.durationSec), 0) as totalDurationSec
            from Playlist p join p.owner o left join p.tracks pt left join pt.track t
            where p.isPublic = true and o.country = :country
            group by p.id, p.name, o.username
            """)
    List<SummaryView> findSummaries(@Param("country") String country);

    @Query("""
            select p.id as id, p.name as name, o.username as ownerUsername,
                   count(pt) as trackCount, coalesce(sum(t.durationSec), 0) as totalDurationSec
            from Playlist p join p.owner o left join p.tracks pt left join pt.track t
            where p.isPublic = true and o.country = :country
            group by p.id, p.name, o.username
            order by coalesce(sum(t.durationSec), 0) desc
            """)
    List<SummaryView> findSummariesSortedByDuration(@Param("country") String country);

    @Query("""
            select p.id as id, p.name as name, o.username as ownerUsername,
                   count(pt) as trackCount, coalesce(sum(t.durationSec), 0) as totalDurationSec
            from Playlist p join p.owner o left join p.tracks pt left join pt.track t
            group by p.id, p.name, o.username, p.createdAt
            order by p.createdAt desc, p.id
            """)
    List<SummaryView> findSummaryPage(Pageable pageable);

    @Query("""
            select p.id as id, p.name as name, o.username as ownerUsername,
                   count(pt) as trackCount, coalesce(sum(t.durationSec), 0) as totalDurationSec
            from Playlist p join p.owner o left join p.tracks pt left join pt.track t
            where o.country = :country
            group by p.id, p.name, o.username, p.createdAt
            order by p.createdAt desc, p.id
            """)
    List<SummaryView> findSummaryPageByCountry(@Param("country") String country, Pageable pageable);

    // ---------- Updates (Bulk, ohne Entities zu laden) ----------

    @Modifying(clearAutomatically = true)
    @Query("""
            update Playlist p set p.description = :description
            where p.owner.id in (select u.id from AppUser u where u.username = :username)
            """)
    int updateDescriptionByOwner(@Param("username") String username, @Param("description") String description);

    @Modifying(clearAutomatically = true)
    @Query("update Playlist p set p.isPublic = :value")
    int setPublicForAll(@Param("value") boolean value);

    // ---------- Delete ----------

    /** Native, weil ON DELETE CASCADE in der DB die playlist_track-Zeilen mitlöscht. */
    @Modifying(clearAutomatically = true)
    @Query(value = """
            DELETE FROM playlist p
            WHERE (SELECT count(*) FROM playlist_track pt WHERE pt.playlist_id = p.id) < :minTracks
            """, nativeQuery = true)
    int deleteWithFewerTracksThan(@Param("minTracks") int minTracks);
}
