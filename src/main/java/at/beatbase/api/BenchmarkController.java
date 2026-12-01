package at.beatbase.api;

import at.beatbase.benchmark.BenchmarkConfig;
import at.beatbase.benchmark.BenchmarkResult;
import at.beatbase.benchmark.BenchmarkService;
import at.beatbase.benchmark.ResultExporter;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.Variant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Benchmarks aus dem Frontend starten und Ergebnisse abrufen. */
@RestController
@RequestMapping("/api/benchmark")
public class BenchmarkController {

    private final BenchmarkService service;
    private final ResultExporter exporter;
    private final RepositoryRegistry registry;
    private final Path resultsDir;

    public BenchmarkController(BenchmarkService service, ResultExporter exporter, RepositoryRegistry registry,
                               @Value("${beatbase.results-dir:results}") String resultsDir) {
        this.service = service;
        this.exporter = exporter;
        this.registry = registry;
        this.resultsDir = Path.of(resultsDir);
    }

    /** Alle Felder optional; fehlende Werte kommen aus {@link BenchmarkConfig#defaults}. */
    public record BenchmarkRequest(List<Integer> scales, List<String> variants, Integer runs, Integer writeRuns,
                                   Integer deleteRuns, Integer warmupScale, String country, String label) { }

    @PostMapping("/{kind:crud|index|schema}")
    public BenchmarkService.Status start(@PathVariable String kind, @RequestBody(required = false) BenchmarkRequest req) {
        BenchmarkConfig d = BenchmarkConfig.defaults(registry.enabled());
        BenchmarkRequest r = req == null ? new BenchmarkRequest(null, null, null, null, null, null, null, null) : req;
        List<Variant> variants = r.variants() == null || r.variants().isEmpty() ? d.variants()
                : r.variants().stream().map(Variant::fromKey).toList();
        BenchmarkConfig cfg = new BenchmarkConfig(
                r.scales() == null || r.scales().isEmpty() ? List.of(100, 1_000, 10_000) : r.scales(),
                variants,
                r.runs() == null ? d.runs() : r.runs(),
                r.writeRuns() == null ? d.writeRuns() : r.writeRuns(),
                r.deleteRuns() == null ? d.deleteRuns() : r.deleteRuns(),
                d.nPlusOneMaxScale(),
                r.warmupScale() == null ? d.warmupScale() : r.warmupScale(),
                r.country() == null ? d.country() : r.country(),
                r.label() == null ? "ui" : r.label());
        return service.start(kind, cfg);
    }

    @GetMapping("/status")
    public BenchmarkService.Status status() {
        return service.status();
    }

    @GetMapping("/latest")
    public Map<String, BenchmarkResult> latest() {
        return service.allLatest();
    }

    @GetMapping("/latest/{kind}")
    public ResponseEntity<BenchmarkResult> latest(@PathVariable String kind) {
        return ResponseEntity.of(service.latest(kind));
    }

    @GetMapping("/files")
    public List<String> files() {
        return exporter.listResultFiles();
    }

    @GetMapping("/files/{name:benchmark_[A-Za-z0-9_.-]+}")
    public ResponseEntity<String> file(@PathVariable String name) throws IOException {
        Path file = resultsDir.resolve(name).normalize();
        if (!file.startsWith(resultsDir.normalize()) || !Files.exists(file)) {
            return ResponseEntity.notFound().build();
        }
        MediaType type = name.endsWith(".json") ? MediaType.APPLICATION_JSON : MediaType.TEXT_PLAIN;
        return ResponseEntity.ok().contentType(new MediaType(type, java.nio.charset.StandardCharsets.UTF_8))
                .body(Files.readString(file));
    }
}
