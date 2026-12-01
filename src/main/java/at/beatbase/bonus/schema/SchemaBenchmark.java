package at.beatbase.bonus.schema;

import at.beatbase.benchmark.BenchmarkConfig;
import at.beatbase.benchmark.BenchmarkResult;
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

/** Bonus B4: Insert-Laufzeit mit und ohne {@code $jsonSchema}-Validator. */
@Component
public class SchemaBenchmark {

    public static final String GROUP = "schema";

    private final MongoPlaylistRepository repo;
    private final PlaylistCollectionManager collection;
    private final EnvironmentInfo environmentInfo;

    public SchemaBenchmark(MongoPlaylistRepository repo, PlaylistCollectionManager collection,
                           EnvironmentInfo environmentInfo) {
        this.repo = repo;
        this.collection = collection;
        this.environmentInfo = environmentInfo;
    }

    public BenchmarkResult run(BenchmarkConfig cfg, ProgressListener listener) {
        Instant started = Instant.now();
        List<Measurement> out = new ArrayList<>();
        boolean previous = collection.isValidatorEnabled();
        try {
            // Warm-up (verworfen)
            SeedData warm = SeedDataGenerator.generate(Math.max(100, cfg.warmupScale()));
            for (boolean on : new boolean[]{false, true}) {
                collection.setValidatorEnabled(on);
                repo.clear();
                repo.seed(warm);
            }
            for (int scale : cfg.scales()) {
                SeedData data = SeedDataGenerator.generate(scale);
                // Reihenfolge abwechseln (aus, an, aus, an …), damit Cache-Effekte beide Varianten gleich treffen
                List<Double> off = new ArrayList<>();
                List<Double> on = new ArrayList<>();
                for (int r = 0; r < cfg.writeRuns(); r++) {
                    for (boolean validator : new boolean[]{false, true}) {
                        collection.setValidatorEnabled(validator);
                        repo.clear();
                        System.gc();
                        double ms = Timer.once(() -> repo.seed(data));
                        (validator ? on : off).add(ms);
                    }
                }
                Measurement mOff = new Measurement(GROUP, "Insert (Bulk)", scale, "ohne-validator", off, scale);
                Measurement mOn = new Measurement(GROUP, "Insert (Bulk)", scale, "mit-validator", on, scale);
                for (Measurement m : List.of(mOff, mOn)) {
                    out.add(m);
                    listener.measured(m);
                }
                listener.log(String.format("    @%d: ohne Validator %.1f ms, mit Validator %.1f ms (+%.1f %%)", scale,
                        mOff.median(), mOn.median(), (mOn.median() / mOff.median() - 1) * 100));
            }
        } finally {
            collection.setValidatorEnabled(previous);
        }
        return new BenchmarkResult(GROUP, cfg.label(), started, Instant.now(), cfg, environmentInfo.collect(), out, List.of());
    }
}
