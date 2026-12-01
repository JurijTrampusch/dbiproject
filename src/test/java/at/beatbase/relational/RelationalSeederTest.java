package at.beatbase.relational;

import at.beatbase.IntegrationTest;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class RelationalSeederTest {

    @Autowired
    RelationalSeeder seeder;
    @Autowired
    JpaPlaylistRepository repo;
    @Autowired
    JdbcTemplate jdbc;

    @Test
    void jpaAndJdbcStrategyProduceSameRowCounts() {
        SeedData data = SeedDataGenerator.generate(500);
        for (RelationalSeeder.Strategy strategy : RelationalSeeder.Strategy.values()) {
            seeder.truncate();
            seeder.seed(data, strategy);
            assertThat(count("app_user")).isEqualTo(data.users().size());
            assertThat(count("artist")).isEqualTo(data.artists().size());
            assertThat(count("track")).isEqualTo(data.tracks().size());
            assertThat(count("playlist")).isEqualTo(500);
            assertThat(count("playlist_track")).isEqualTo(data.playlistTrackCount());
        }
    }

    /** JDBC-Seeder und Hibernate teilen sich die Sequences (pooled-lo), danach darf kein ID-Konflikt entstehen. */
    @Test
    void jpaInsertAfterJdbcSeedHasNoIdCollision() {
        seeder.truncate();
        seeder.seed(SeedDataGenerator.generate(50), RelationalSeeder.Strategy.JDBC);
        String owner = jdbc.queryForObject("SELECT username FROM app_user LIMIT 1", String.class);
        var created = repo.create(new at.beatbase.core.Dtos.CreatePlaylistRequest("After JDBC", null, true, owner, 3));
        assertThat(repo.findById(created.id())).isPresent();
        assertThat(count("playlist")).isEqualTo(51);
    }

    private long count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
    }
}
