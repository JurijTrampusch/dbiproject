package at.beatbase.benchmark;

import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.core.Variant;
import at.beatbase.relational.JpaPlaylistRepository;
import at.beatbase.relational.RelationalSeeder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Führt die CRUD-Benchmarks für alle Varianten nacheinander aus.
 *
 * <h2>Messmethode</h2>
 * <ol>
 *   <li>Die Seed-Daten werden pro Skalierung EINMAL erzeugt (nicht gemessen) und für alle Varianten verwendet.</li>
 *   <li>Ein globaler Warm-up-Durchgang (kleine Skalierung, alle Operationen) wird verworfen,
 *       damit JIT-Compiler, Connection-Pools und Caches warm sind.</li>
 *   <li>Writes: DB leeren (nicht gemessen), dann Bulk-Insert messen, {@code writeRuns} Mal.</li>
 *   <li>Finds/Updates: 1 verworfener Warm-up-Lauf + {@code runs} gemessene Läufe.</li>
 *   <li>Delete: {@code deleteRuns} Läufe, vor jedem weiteren Lauf wird neu geseedet (nicht gemessen).</li>
 *   <li>Gemessen wird mit {@link System#nanoTime()} direkt um den Repository-Aufruf, inklusive
 *       Materialisierung in die gemeinsamen DTOs.</li>
 * </ol>
 */
@Component
public class BenchmarkRunner {

    public static final String GROUP = "crud";

    private final RepositoryRegistry registry;
    private final EnvironmentInfo environmentInfo;

    public BenchmarkRunner(RepositoryRegistry registry, EnvironmentInfo environmentInfo) {
        this.registry = registry;
        this.environmentInfo = environmentInfo;
    }

    public BenchmarkResult run(BenchmarkConfig cfg, ProgressListener listener) {
        Instant started = Instant.now();
        List<Measurement> measurements = new ArrayList<>();

        if (cfg.warmupScale() > 0) {
            listener.log("Warm-up mit " + cfg.warmupScale() + " Playlists (wird verworfen) …");
            SeedData warm = SeedDataGenerator.generate(cfg.warmupScale());
            for (Variant v : cfg.variants()) {
                runScale(cfg, warm, cfg.warmupScale(), registry.get(v), 1, 1, 1, new ArrayList<>(), ProgressListener.NONE);
            }
        }

        int total = cfg.scales().size() * cfg.variants().size();
        int done = 0;
        for (int scale : cfg.scales()) {
            listener.log("Erzeuge Seed-Daten für " + scale + " Playlists …");
            SeedData data = SeedDataGenerator.generate(scale);
            listener.log("  " + data);
            for (Variant v : cfg.variants()) {
                listener.log(">> " + v.label() + " @ " + scale);
                runScale(cfg, data, scale, registry.get(v), cfg.runs(), cfg.writeRuns(), cfg.deleteRuns(),
                        measurements, listener);
                listener.progress(++done, total);
            }
            data = null;   // für den GC freigeben, bevor die nächste Skalierung erzeugt wird
            System.gc();
        }
        return new BenchmarkResult(GROUP, cfg.label(), started, Instant.now(), cfg, environmentInfo.collect(),
                measurements, List.of());
    }

    private void runScale(BenchmarkConfig cfg, SeedData data, int scale, PlaylistBenchmarkRepository repo,
                          int runs, int writeRuns, int deleteRuns, List<Measurement> out, ProgressListener listener) {
        Variant v = repo.variant();
        String owner = topOwner(data);
        String artist = topArtist(data);

        // ---------------------------------------------------------------- Ping
        record(out, listener, measure(Operation.PING, scale, v, Math.max(10, runs * 4), true, i -> {
            repo.ping();
            return 1;
        }));

        // ---------------------------------------------------------------- Writes
        if (repo instanceof JpaPlaylistRepository jpa) {
            jpa.setSeedStrategy(RelationalSeeder.Strategy.JDBC);
            record(out, listener, measureWrites(Operation.INSERT_JDBC, scale, repo, data, writeRuns));
            jpa.setSeedStrategy(RelationalSeeder.Strategy.JPA);
        }
        record(out, listener, measureWrites(Operation.INSERT, scale, repo, data, writeRuns));
        repo.prepareForReads();

        // ---------------------------------------------------------------- Finds
        record(out, listener, measure(Operation.FIND_ALL, scale, v, runs, true, i -> repo.findAll().size()));
        if (repo instanceof JpaPlaylistRepository jpa && scale <= cfg.nPlusOneMaxScale()) {
            record(out, listener, measure(Operation.FIND_ALL_NAIVE, scale, v, Math.min(runs, 3), true,
                    i -> jpa.findAllNaive().size()));
        }
        record(out, listener, measure(Operation.FIND_FILTER, scale, v, runs, true,
                i -> repo.findPublicByCountry(cfg.country()).size()));
        record(out, listener, measure(Operation.FIND_PROJECTION, scale, v, runs, true,
                i -> repo.findSummaries(cfg.country()).size()));
        record(out, listener, measure(Operation.FIND_SORTED, scale, v, runs, true,
                i -> repo.findSummariesSortedByDuration(cfg.country()).size()));

        // ---------------------------------------------------------------- Bonus: Aggregation
        record(out, listener, measure(Operation.AGGREGATION, scale, v, runs, true,
                i -> repo.topArtistsByCountry(10).size()));

        // ---------------------------------------------------------------- Updates
        record(out, listener, measure(Operation.UPDATE_FILTER, scale, v, runs, true,
                i -> repo.updateDescriptionByOwner(owner, "Benchmark-Update #" + i)));
        // abwechselnd true/false: MongoDB überspringt Updates, die nichts ändern (nModified = 0),
        // PostgreSQL schreibt dagegen immer eine neue Zeilenversion. Durch das Abwechseln wird in beiden DBs wirklich geschrieben.
        record(out, listener, measure(Operation.UPDATE_ALL, scale, v, runs, true,
                i -> repo.setPublicForAll(i % 2 == 1)));
        String[] currentName = {artist};
        record(out, listener, measure(Operation.UPDATE_RENAME_ARTIST, scale, v, runs, true, i -> {
            String newName = artist + " #" + i;
            long n = repo.renameArtist(currentName[0], newName);
            currentName[0] = newName;
            return n;
        }));
        repo.renameArtist(currentName[0], artist);   // Ursprungszustand wiederherstellen (nicht gemessen)

        // ---------------------------------------------------------------- Delete
        List<Double> samples = new ArrayList<>();
        long deleted = 0;
        for (int r = 0; r < deleteRuns; r++) {
            if (r > 0) {
                repo.clear();
                repo.seed(data);
                repo.prepareForReads();
            }
            System.gc();
            long t0 = System.nanoTime();
            deleted = repo.deleteWithFewerTracksThan(8);
            samples.add((System.nanoTime() - t0) / 1_000_000.0);
        }
        record(out, listener, new Measurement(GROUP, Operation.DELETE_FILTER.label(), scale, v.key(), samples, deleted));
    }

    private Measurement measureWrites(Operation op, int scale, PlaylistBenchmarkRepository repo, SeedData data, int runs) {
        List<Double> samples = new ArrayList<>();
        for (int r = 0; r < runs; r++) {
            repo.clear();
            System.gc();
            long t0 = System.nanoTime();
            repo.seed(data);
            samples.add((System.nanoTime() - t0) / 1_000_000.0);
        }
        return new Measurement(GROUP, op.label(), scale, repo.variant().key(), samples, data.playlists().size());
    }

    /** Iteration 0 ist der Warm-up-Lauf (wird verworfen), 1..runs werden gemessen. */
    private Measurement measure(Operation op, int scale, Variant v, int runs, boolean warmup, Timer.Action action) {
        return Timer.measure(GROUP, op.label(), scale, v.key(), runs, warmup, action);
    }

    private static void record(List<Measurement> out, ProgressListener listener, Measurement m) {
        out.add(m);
        listener.measured(m);
        listener.log(String.format("    %-40s %10.2f ms  (n=%d, Ergebnis=%d)", m.operation(), m.median(),
                m.samplesMs().size(), m.resultCount()));
    }

    /** Owner mit den meisten Playlists (deterministisch, bei Gleichstand kleinste ID). */
    public static String topOwner(SeedData data) {
        Map<Long, Integer> counts = new HashMap<>();
        data.playlists().forEach(p -> counts.merge(p.ownerId(), 1, Integer::sum));
        long id = counts.entrySet().stream()
                .max(Comparator.<Map.Entry<Long, Integer>>comparingInt(Map.Entry::getValue)
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .orElseThrow().getKey();
        return data.user(id).username();
    }

    /** Künstler mit den meisten Vorkommen in Playlists: der Worst Case für das Embedded-Modell. */
    public static String topArtist(SeedData data) {
        Map<Long, Integer> counts = new HashMap<>();
        data.playlists().forEach(p -> p.tracks().forEach(t ->
                counts.merge(data.track(t.trackId()).artistId(), 1, Integer::sum)));
        long id = counts.entrySet().stream()
                .max(Comparator.<Map.Entry<Long, Integer>>comparingInt(Map.Entry::getValue)
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .orElseThrow().getKey();
        return data.artist(id).name();
    }
}
