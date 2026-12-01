package at.beatbase.benchmark;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Ergebnis eines kompletten Benchmark-Laufs (wird als CSV, Markdown und JSON exportiert).
 *
 * @param kind        "crud", "index" oder "schema"
 * @param environment Infos zur Umgebung (JVM, DB-Versionen, CPU …)
 * @param extras      zusätzliche Daten, z. B. explain()-Auswertungen beim Index-Benchmark
 */
public record BenchmarkResult(String kind, String label, Instant startedAt, Instant finishedAt,
                              BenchmarkConfig config, Map<String, String> environment,
                              List<Measurement> measurements, List<Map<String, Object>> extras) {
}
