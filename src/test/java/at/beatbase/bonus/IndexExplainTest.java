package at.beatbase.bonus;

import at.beatbase.IntegrationTest;
import at.beatbase.benchmark.BenchmarkRunner;
import at.beatbase.bonus.index.ExplainService;
import at.beatbase.bonus.index.ExplainService.ExplainSummary;
import at.beatbase.bonus.index.ExplainService.NamedQuery;
import at.beatbase.bonus.index.IndexMode;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.mongo.embedded.MongoPlaylistRepository;
import at.beatbase.mongo.embedded.PlaylistCollectionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/** Bonus B5: explain() zeigt COLLSCAN ohne Index und IXSCAN mit Index. */
@IntegrationTest
class IndexExplainTest {

    private static final SeedData DATA = SeedDataGenerator.generate(2_000);

    @Autowired
    PlaylistCollectionManager collection;
    @Autowired
    MongoPlaylistRepository repo;
    @Autowired
    ExplainService explain;

    @BeforeEach
    void seed() {
        collection.setIndexMode(IndexMode.NONE);
        repo.clear();
        repo.seed(DATA);
    }

    @AfterEach
    void reset() {
        collection.setIndexMode(IndexMode.NONE);
    }

    private ExplainSummary run(NamedQuery q) {
        return explain.explain(q, "AT", BenchmarkRunner.topOwner(DATA), BenchmarkRunner.topArtist(DATA));
    }

    @Test
    void withoutIndexEveryQueryIsACollectionScan() {
        for (NamedQuery q : NamedQuery.values()) {
            ExplainSummary s = run(q);
            assertThat(s.plan()).as(q.label()).contains("COLLSCAN");
            assertThat(s.totalDocsExamined()).as(q.label()).isEqualTo(2_000);
        }
    }

    @Test
    void withSingleIndexesQueriesUseIxscan() {
        collection.setIndexMode(IndexMode.SINGLE);
        for (NamedQuery q : NamedQuery.values()) {
            ExplainSummary s = run(q);
            assertThat(s.plan()).as(q.label()).contains("IXSCAN").doesNotContain("COLLSCAN");
            if (q != NamedQuery.FIND_SORTED) {
                assertThat(s.totalDocsExamined()).as(q.label()).isLessThan(2_000);
            }
        }
    }

    /**
     * Die Falle aus dem Benchmark: Mit Einzel-Indizes kann der Planer für Find d) den Sortier-Index
     * (totalDurationSec) wählen. Dann vermeidet er die SORT-Stufe, liest aber deutlich mehr Dokumente
     * als Treffer. Der ESR-Index liest genau die Treffer.
     */
    @Test
    void esrIndexReadsFewerDocumentsThanSingleIndexesForSortedQuery() {
        collection.setIndexMode(IndexMode.SINGLE);
        ExplainSummary single = run(NamedQuery.FIND_SORTED);
        collection.setIndexMode(IndexMode.COMPOUND);
        ExplainSummary esr = run(NamedQuery.FIND_SORTED);
        assertThat(esr.totalDocsExamined()).isEqualTo(esr.nReturned()).isLessThan(single.totalDocsExamined());
    }

    @Test
    void compoundEsrIndexAvoidsInMemorySort() {
        collection.setIndexMode(IndexMode.COMPOUND);
        ExplainSummary sorted = run(NamedQuery.FIND_SORTED);
        assertThat(sorted.indexName()).contains("esr_country_public_duration");
        assertThat(sorted.plan()).doesNotContain("SORT");                  // Sortierung kommt aus dem Index
        assertThat(sorted.totalKeysExamined()).isEqualTo(sorted.nReturned()); // perfekter Index: keine Schlüssel zu viel
    }

    @Test
    void indexesSurviveClearAndCanBeRemoved() {
        collection.setIndexMode(IndexMode.COMPOUND);
        repo.clear();
        assertThat(collection.indexNames()).contains("bb_esr_country_public_duration", "bb_artistName");
        collection.setIndexMode(IndexMode.NONE);
        assertThat(collection.indexNames()).containsExactly("_id_");
    }
}
