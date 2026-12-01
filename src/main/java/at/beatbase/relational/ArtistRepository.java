package at.beatbase.relational;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ArtistRepository extends JpaRepository<Artist, Long> {

    /** Im relationalen Modell ist das genau EINE Zeile, weil der Name nicht redundant gespeichert ist. */
    @Modifying(clearAutomatically = true)
    @Query("update Artist a set a.name = :newName where a.name = :oldName")
    int rename(@Param("oldName") String oldName, @Param("newName") String newName);
}
