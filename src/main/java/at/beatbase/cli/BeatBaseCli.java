package at.beatbase.cli;

import at.beatbase.benchmark.BenchmarkConfig;
import at.beatbase.benchmark.BenchmarkResult;
import at.beatbase.benchmark.BenchmarkRunner;
import at.beatbase.benchmark.ProgressListener;
import at.beatbase.benchmark.ResultExporter;
import at.beatbase.bonus.index.IndexBenchmark;
import at.beatbase.bonus.schema.SchemaBenchmark;
import at.beatbase.core.Dtos.ArtistRanking;
import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.core.Variant;
import at.beatbase.relational.JpaPlaylistRepository;
import at.beatbase.relational.RelationalSeeder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Kommandozeilen-Modi (ohne Webserver):
 * <pre>
 * java -jar beatbase.jar --mode=seed --db=relational --count=1000 [--strategy=jpa|jdbc]
 * java -jar beatbase.jar --mode=seed --db=all --count=1000
 * java -jar beatbase.jar --mode=benchmark --all
 * java -jar beatbase.jar --mode=benchmark --scales=100,1000 --variants=rel,mongo --runs=5 --label=local
 * java -jar beatbase.jar --mode=benchmark-index  [--scales=10000,100000]
 * java -jar beatbase.jar --mode=benchmark-schema [--scales=1000,10000,100000]
 * java -jar beatbase.jar --mode=benchmark-bonus   (Index + Schema hintereinander)
 * java -jar beatbase.jar --mode=aggregation       (Top-10-Künstler aller Varianten + Gleichheitsprüfung)
 * java -jar beatbase.jar --mode=ping [--count=50] (Latenz, z. B. für Atlas)
 * </pre>
 */
@Component
public class BeatBaseCli implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BeatBaseCli.class);

    private final RepositoryRegistry registry;
    private final BenchmarkRunner benchmark;
    private final IndexBenchmark indexBenchmark;
    private final SchemaBenchmark schemaBenchmark;
    private final ResultExporter exporter;
    private final ConfigurableApplicationContext context;

    public BeatBaseCli(RepositoryRegistry registry, BenchmarkRunner benchmark, IndexBenchmark indexBenchmark,
                       SchemaBenchmark schemaBenchmark, ResultExporter exporter, ConfigurableApplicationContext context) {
        this.registry = registry;
        this.benchmark = benchmark;
        this.indexBenchmark = indexBenchmark;
        this.schemaBenchmark = schemaBenchmark;
        this.exporter = exporter;
        this.context = context;
    }

    @Override
    public void run(ApplicationArguments args) {
        String mode = opt(args, "mode", null);
        if (mode == null) {
            return;   // Webserver-Modus
        }
        int exitCode = 0;
        try {
            switch (mode) {
                case "seed" -> seed(args);
                case "benchmark" -> runAndExport(benchmark::run, config(args, List.of(100, 1_000, 100_000)));
                case "benchmark-index" -> runAndExport(indexBenchmark::run, config(args, List.of(10_000, 100_000)));
                case "benchmark-schema" -> runAndExport(schemaBenchmark::run, config(args, List.of(1_000, 10_000, 100_000)));
                case "benchmark-bonus" -> {
                    runAndExport(indexBenchmark::run, config(args, List.of(10_000, 100_000)));
                    runAndExport(schemaBenchmark::run, config(args, List.of(1_000, 10_000, 100_000)));
                }
                case "aggregation" -> aggregation(args);
                case "ping" -> ping(args);
                default -> throw new IllegalArgumentException("Unbekannter Modus: " + mode);
            }
        } catch (Exception e) {
            log.error("Fehler im Modus {}", mode, e);
            exitCode = 1;
        }
        int code = exitCode;
        System.exit(SpringApplication.exit(context, () -> code));
    }

    // ------------------------------------------------------------------ seed

    private void seed(ApplicationArguments args) {
        int count = Integer.parseInt(opt(args, "count", "1000"));
        String db = opt(args, "db", "all");
        List<Variant> variants = db.equals("all") ? registry.enabled()
                : Arrays.stream(db.split(",")).map(Variant::fromKey).toList();
        SeedData data = SeedDataGenerator.generate(count);
        log.info("Seed-Daten: {}", data);
        for (Variant v : variants) {
            PlaylistBenchmarkRepository repo = registry.get(v);
            if (repo instanceof JpaPlaylistRepository jpa) {
                jpa.setSeedStrategy(RelationalSeeder.Strategy.valueOf(opt(args, "strategy", "jpa").toUpperCase()));
            }
            repo.clear();
            long t0 = System.nanoTime();
            repo.seed(data);
            double ms = (System.nanoTime() - t0) / 1_000_000.0;
            repo.prepareForReads();
            log.info("[OK] {}: {} Playlists in {} ms geschrieben (count = {})", v.label(), count,
                    String.format("%.1f", ms), repo.count());
        }
    }

    // ------------------------------------------------------------------ benchmark

    private BenchmarkConfig config(ApplicationArguments args, List<Integer> defaultScales) {
        BenchmarkConfig cfg = BenchmarkConfig.defaults(registry.enabled()).withScales(defaultScales);
        if (args.containsOption("scales")) {
            cfg = cfg.withScales(Arrays.stream(opt(args, "scales", "").split(","))
                    .map(String::trim).map(s -> s.replace("_", "")).map(Integer::parseInt).toList());
        }
        if (args.containsOption("variants")) {
            cfg = cfg.withVariants(Arrays.stream(opt(args, "variants", "").split(",")).map(Variant::fromKey).toList());
        }
        cfg = cfg.withRuns(Integer.parseInt(opt(args, "runs", String.valueOf(cfg.runs()))),
                Integer.parseInt(opt(args, "write-runs", String.valueOf(cfg.writeRuns()))),
                Integer.parseInt(opt(args, "delete-runs", String.valueOf(cfg.deleteRuns()))));
        cfg = cfg.withWarmupScale(Integer.parseInt(opt(args, "warmup", String.valueOf(cfg.warmupScale()))));
        cfg = cfg.withLabel(opt(args, "label", cfg.label()));
        return cfg;
    }

    private void runAndExport(java.util.function.BiFunction<BenchmarkConfig, ProgressListener, BenchmarkResult> job,
                              BenchmarkConfig cfg) {
        log.info("Benchmark-Konfiguration: {}", cfg);
        BenchmarkResult result = job.apply(cfg, message -> log.info(message));
        ResultExporter.Files3 files = exporter.export(result);
        System.out.println();
        System.out.println(exporter.table(result.measurements()));
        log.info("Ergebnisse gespeichert: {} | {} | {}", files.csv(), files.markdown(), files.json());
    }

    // ------------------------------------------------------------------ aggregation

    private void aggregation(ApplicationArguments args) {
        int limit = Integer.parseInt(opt(args, "limit", "10"));
        Map<Variant, List<ArtistRanking>> results = new LinkedHashMap<>();
        for (Variant v : registry.enabled()) {
            PlaylistBenchmarkRepository repo = registry.get(v);
            repo.topArtistsByCountry(limit);   // Warm-up
            long t0 = System.nanoTime();
            List<ArtistRanking> rows = repo.topArtistsByCountry(limit);
            log.info("{}: {} Zeilen in {} ms", v.label(), rows.size(), String.format("%.1f", (System.nanoTime() - t0) / 1e6));
            results.put(v, rows);
        }
        List<List<ArtistRanking>> distinct = new ArrayList<>(results.values().stream().distinct().toList());
        log.info(distinct.size() == 1 ? "[OK] Alle Varianten liefern dasselbe Ergebnis"
                : "[FEHLER] Ergebnisse unterscheiden sich zwischen den Varianten!");
        results.values().stream().findFirst().ifPresent(rows -> rows.stream().limit(30).forEach(r ->
                System.out.printf("%-3s %-40s %6d%n", r.country(), r.artistName(), r.occurrences())));
    }

    // ------------------------------------------------------------------ ping

    private void ping(ApplicationArguments args) {
        int count = Integer.parseInt(opt(args, "count", "50"));
        for (Variant v : registry.enabled()) {
            PlaylistBenchmarkRepository repo = registry.get(v);
            repo.ping();
            List<Double> samples = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                long t0 = System.nanoTime();
                repo.ping();
                samples.add((System.nanoTime() - t0) / 1e6);
            }
            samples.sort(Double::compare);
            log.info("{}: Ping Median {} ms, p95 {} ms", v.label(),
                    String.format("%.2f", samples.get(samples.size() / 2)),
                    String.format("%.2f", samples.get((int) (samples.size() * 0.95))));
        }
    }

    private static String opt(ApplicationArguments args, String name, String def) {
        List<String> values = args.getOptionValues(name);
        return values == null || values.isEmpty() ? def : values.get(0);
    }
}
