package at.beatbase.bonus.index;

import at.beatbase.benchmark.BenchmarkConfig;
import at.beatbase.benchmark.BenchmarkResult;
import at.beatbase.benchmark.BenchmarkRunner;
import at.beatbase.benchmark.EnvironmentInfo;
import at.beatbase.benchmark.Measurement;
import at.beatbase.benchmark.ProgressListener;
import at.beatbase.benchmark.Timer;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.mongo.embedded.MongoPlaylistRepository;
import at.beatbase.mongo.embedded.PlaylistCollectionManager;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bonus B5: Alle Finds (plus Update/Delete mit Filter) mit und ohne Index auf dem Embedded-Modell.
 * Pro Index-Modus werden außerdem die Insert-Kosten gemessen (Indizes müssen beim Schreiben
 * mitgepflegt werden) und die {@code explain()}-Pläne gesammelt.
 */
@Component
public class IndexBenchmark {

    public static final String GROUP = "index";

    private final MongoPlaylistRepository repo;
    private final PlaylistCollectionManager collection;
    private final ExplainService explain;
    private final EnvironmentInfo environmentInfo;

    public IndexBenchmark(MongoPlaylistRepository repo, PlaylistCollectionManager collection,
                          ExplainService explain, EnvironmentInfo environmentInfo) {
        this.repo = repo;
        this.collection = collection;
        this.explain = explain;
        this.environmentInfo = environmentInfo;
    }

    public BenchmarkResult run(BenchmarkConfig cfg, ProgressListener listener) {
        Instant started = Instant.now();
        List<Measurement> out = new ArrayList<>();
        List<Map<String, Object>> extras = new ArrayList<>();
        IndexMode previous = collection.getIndexMode();
        String country = cfg.country();
        try {
            for (int scale : cfg.scales()) {
                SeedData data = SeedDataGenerator.generate(scale);
                String owner = BenchmarkRunner.topOwner(data);
                String artist = BenchmarkRunner.topArtist(data);
                for (IndexMode mode : IndexMode.values()) {
                    String v = mode.name().toLowerCase(Locale.ROOT);
                    listener.log(">> Index-Modus " + mode + " @ " + scale);
                    collection.setIndexMode(mode);

                    // Insert-Kosten: recreate() legt die Indizes VOR dem Insert an
                    List<Double> writes = new ArrayList<>();
                    for (int r = 0; r < cfg.writeRuns(); r++) {
                        repo.clear();
                        System.gc();
                        writes.add(Timer.once(() -> repo.seed(data)));
                    }
                    add(out, listener, new Measurement(GROUP, "Insert (Bulk)", scale, v, writes, scale));

                    add(out, listener, Timer.measure(GROUP, "Find b) Filter (public, AT)", scale, v, cfg.runs(), true,
                            i -> repo.findPublicByCountry(country).size()));
                    add(out, listener, Timer.measure(GROUP, "Find c) Filter + Projektion", scale, v, cfg.runs(), true,
                            i -> repo.findSummaries(country).size()));
                    add(out, listener, Timer.measure(GROUP, "Find d) Filter + Projektion + Sort", scale, v, cfg.runs(), true,
                            i -> repo.findSummariesSortedByDuration(country).size()));
                    add(out, listener, Timer.measure(GROUP, "Find Playlists mit Künstler X (count)", scale, v, cfg.runs(), true,
                            i -> repo.countByArtist(artist)));
                    add(out, listener, Timer.measure(GROUP, "Update mit Filter (Owner)", scale, v, cfg.runs(), true,
                            i -> repo.updateDescriptionByOwner(owner, "Index-Benchmark #" + i)));
                    String[] current = {artist};
                    add(out, listener, Timer.measure(GROUP, "Update Künstler umbenennen", scale, v, cfg.runs(), true, i -> {
                        String next = artist + " #" + i;
                        long n = repo.renameArtist(current[0], next);
                        current[0] = next;
                        return n;
                    }));
                    repo.renameArtist(current[0], artist);

                    for (ExplainService.NamedQuery q : ExplainService.NamedQuery.values()) {
                        extras.add(explain.explain(q, country, owner, artist).toMap(mode.name(), scale));
                    }

                    long[] deleted = new long[1];
                    double ms = Timer.once(() -> deleted[0] = repo.deleteWithFewerTracksThan(8));
                    add(out, listener, new Measurement(GROUP, "Delete mit Filter (trackCount < 8)", scale, v,
                            List.of(ms), deleted[0]));
                }
            }
        } finally {
            collection.setIndexMode(previous);
        }
        return new BenchmarkResult(GROUP, cfg.label(), started, Instant.now(), cfg, environmentInfo.collect(), out, extras);
    }

    private static void add(List<Measurement> out, ProgressListener listener, Measurement m) {
        out.add(m);
        listener.measured(m);
        listener.log(String.format("    %-40s %10.2f ms  (Ergebnis=%d)", m.operation(), m.median(), m.resultCount()));
    }
}
