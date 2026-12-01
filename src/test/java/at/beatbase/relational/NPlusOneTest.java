package at.beatbase.relational;

import at.beatbase.IntegrationTest;
import at.beatbase.core.SeedDataGenerator;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Macht das N+1-Problem messbar: Hibernate-Statistik zählt die abgesetzten SQL-Abfragen.
 * Mit JOIN FETCH ist es genau 1 Abfrage, naiv (LAZY nachladen) sind es hunderte.
 */
@IntegrationTest
class NPlusOneTest {

    @Autowired
    JpaPlaylistRepository repo;
    @Autowired
    EntityManagerFactory emf;

    Statistics stats;

    @BeforeEach
    void setUp() {
        repo.clear();
        repo.seed(SeedDataGenerator.generate(100));
        stats = emf.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
    }

    @Test
    void joinFetchLoadsEverythingWithOneQuery() {
        assertThat(repo.findAll()).hasSize(100);
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void naiveLazyLoadingCausesNPlusOneQueries() {
        assertThat(repo.findAllNaive()).hasSize(100);
        long queries = stats.getPrepareStatementCount();
        System.out.println("Naiv: " + queries + " SQL-Abfragen für 100 Playlists");
        // 1 (Playlists) + 100 (Track-Listen) + Owner + Tracks + Artists, die noch nicht im Persistence Context sind
        assertThat(queries).isGreaterThan(100);
    }

    @Test
    void projectionIsASingleQueryWithoutEntities() {
        assertThat(repo.findSummaries("AT")).isNotEmpty();
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
        assertThat(stats.getEntityLoadCount()).isZero();
    }
}
