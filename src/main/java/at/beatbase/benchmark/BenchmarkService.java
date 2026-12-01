package at.beatbase.benchmark;

import at.beatbase.bonus.index.IndexBenchmark;
import at.beatbase.bonus.live.LiveEventService;
import at.beatbase.bonus.schema.SchemaBenchmark;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;

/**
 * Führt Benchmarks asynchron aus (für REST-API/Frontend) und hält Status und letzte Ergebnisse.
 * Es läuft immer höchstens ein Benchmark gleichzeitig, sonst würden sich die Messungen gegenseitig stören.
 */
@Service
public class BenchmarkService {

    private static final Logger log = LoggerFactory.getLogger(BenchmarkService.class);

    private final BenchmarkRunner crud;
    private final IndexBenchmark index;
    private final SchemaBenchmark schema;
    private final ResultExporter exporter;
    private final LiveEventService live;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "benchmark");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, BenchmarkResult> latest = new ConcurrentHashMap<>();
    private volatile Status status = Status.idle();

    public BenchmarkService(BenchmarkRunner crud, IndexBenchmark index, SchemaBenchmark schema,
                            ResultExporter exporter, LiveEventService live) {
        this.crud = crud;
        this.index = index;
        this.schema = schema;
        this.exporter = exporter;
        this.live = live;
        for (String kind : List.of("crud", "index", "schema")) {
            exporter.loadLatest(kind).ifPresent(r -> latest.put(kind, r));
        }
    }

    public record Status(boolean running, String kind, Instant startedAt, int done, int total,
                         List<String> log, String error, String lastFile) {
        static Status idle() {
            return new Status(false, null, null, 0, 0, List.of(), null, null);
        }
    }

    public synchronized Status start(String kind, BenchmarkConfig cfg) {
        if (status.running()) {
            throw new IllegalStateException("Es läuft bereits ein Benchmark");
        }
        BiFunction<BenchmarkConfig, ProgressListener, BenchmarkResult> job = switch (kind) {
            case "crud" -> crud::run;
            case "index" -> index::run;
            case "schema" -> schema::run;
            default -> throw new IllegalArgumentException("Unbekannter Benchmark: " + kind);
        };
        List<String> lines = Collections.synchronizedList(new ArrayList<>());
        status = new Status(true, kind, Instant.now(), 0, cfg.scales().size() * Math.max(1, cfg.variants().size()),
                lines, null, null);
        ProgressListener listener = new ProgressListener() {
            @Override
            public void log(String message) {
                log.info(message);
                lines.add(message);
                live.publish("progress", Map.of("kind", kind, "message", message));
            }

            @Override
            public void measured(Measurement m) {
                live.publish("measurement", m);
            }

            @Override
            public void progress(int done, int total) {
                Status s = status;
                status = new Status(true, kind, s.startedAt(), done, total, lines, null, null);
            }
        };
        executor.submit(() -> {
            try {
                BenchmarkResult result = job.apply(cfg, listener);
                ResultExporter.Files3 files = exporter.export(result);
                latest.put(kind, result);
                listener.log("[OK] Fertig. Ergebnisse: " + files.markdown());
                status = new Status(false, kind, status.startedAt(), status.total(), status.total(), lines, null,
                        files.markdown().getFileName().toString());
                live.publish("finished", Map.of("kind", kind));
            } catch (Exception e) {
                log.error("Benchmark fehlgeschlagen", e);
                status = new Status(false, kind, status.startedAt(), status.done(), status.total(), lines,
                        e.getClass().getSimpleName() + ": " + e.getMessage(), null);
                live.publish("finished", Map.of("kind", kind, "error", String.valueOf(e.getMessage())));
            }
        });
        return status;
    }

    public Status status() {
        Status s = status;
        List<String> tail;
        synchronized (s.log()) {
            tail = new ArrayList<>(s.log().subList(Math.max(0, s.log().size() - 200), s.log().size()));
        }
        return new Status(s.running(), s.kind(), s.startedAt(), s.done(), s.total(), tail, s.error(), s.lastFile());
    }

    public Optional<BenchmarkResult> latest(String kind) {
        return Optional.ofNullable(latest.get(kind));
    }

    public Map<String, BenchmarkResult> allLatest() {
        return new LinkedHashMap<>(latest);
    }
}
