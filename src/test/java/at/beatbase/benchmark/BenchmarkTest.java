package at.beatbase.benchmark;

import at.beatbase.IntegrationTest;
import at.beatbase.bonus.index.IndexBenchmark;
import at.beatbase.bonus.schema.SchemaBenchmark;
import at.beatbase.core.RepositoryRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Benchmarks als JUnit-Tests (Testcontainers). Sie laufen NICHT bei {@code mvnw test}, sondern nur mit
 * {@code ./mvnw test -Pbenchmark}. Die Laufzeiten werden geloggt und nach target/results exportiert.
 * Für die offiziellen Zahlen wird der CLI-Modus im Docker-Netzwerk verwendet (siehe README).
 */
@Tag("benchmark")
@IntegrationTest
class BenchmarkTest {

    private static final Logger log = LoggerFactory.getLogger(BenchmarkTest.class);

    @Autowired
    BenchmarkRunner runner;
    @Autowired
    IndexBenchmark indexBenchmark;
    @Autowired
    SchemaBenchmark schemaBenchmark;
    @Autowired
    ResultExporter exporter;
    @Autowired
    RepositoryRegistry registry;

    private BenchmarkConfig config(List<Integer> scales) {
        return BenchmarkConfig.defaults(registry.enabled()).withScales(scales).withRuns(3, 2, 2)
                .withWarmupScale(100).withLabel("junit");
    }

    @Test
    void crudBenchmark() {
        BenchmarkResult result = runner.run(config(List.of(100, 1_000)), log::info);
        log.info("\n{}", exporter.table(result.measurements()));
        exporter.export(result);
        assertThat(result.measurements()).isNotEmpty()
                .allSatisfy(m -> assertThat(m.median()).isPositive());
    }

    @Test
    void indexBenchmark() {
        BenchmarkResult result = indexBenchmark.run(config(List.of(5_000)), log::info);
        log.info("\n{}", exporter.table(result.measurements()));
        exporter.export(result);
        assertThat(result.extras()).isNotEmpty();
    }

    @Test
    void schemaBenchmark() {
        BenchmarkResult result = schemaBenchmark.run(config(List.of(1_000)), log::info);
        log.info("\n{}", exporter.table(result.measurements()));
        exporter.export(result);
        assertThat(result.measurements()).hasSize(2);
    }
}
