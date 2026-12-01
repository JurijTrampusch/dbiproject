package at.beatbase.api;

import at.beatbase.benchmark.BenchmarkRunner;
import at.beatbase.bonus.live.LiveEventService;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.core.Variant;
import at.beatbase.mongo.embedded.PlaylistCollectionManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Metadaten fürs Frontend und K6 sowie der SSE-Stream fürs Live-Dashboard. */
@RestController
@RequestMapping("/api")
public class MetaController {

    private final RepositoryRegistry registry;
    private final PlaylistCollectionManager collection;
    private final LiveEventService live;

    public MetaController(RepositoryRegistry registry, PlaylistCollectionManager collection, LiveEventService live) {
        this.registry = registry;
        this.collection = collection;
        this.live = live;
    }

    @GetMapping("/meta")
    public Map<String, Object> meta() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("variants", registry.enabled().stream()
                .map(v -> Map.of("key", v.key(), "label", v.label())).toList());
        m.put("countries", List.of("AT", "DE", "CH", "US", "GB", "FR", "IT", "SE", "NL"));
        m.put("indexMode", collection.getIndexMode());
        m.put("validatorEnabled", collection.isValidatorEnabled());
        m.put("liveStatus", live.status());
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Variant v : registry.enabled()) {
            try {
                counts.put(v.key(), registry.get(v).count());
            } catch (Exception e) {
                counts.put(v.key(), -1L);
            }
        }
        m.put("counts", counts);
        return m;
    }

    /**
     * Deterministische Testwerte (Owner mit den meisten Playlists, häufigster Künstler) für eine
     * Skalierung. Damit nutzen K6-Skripte dieselben Parameter wie der Java-Benchmark.
     */
    @GetMapping("/meta/sample")
    public Map<String, Object> sample(@RequestParam(defaultValue = "1000") int count) {
        SeedData data = SeedDataGenerator.generate(count);
        return Map.of("count", count, "owner", BenchmarkRunner.topOwner(data), "artist", BenchmarkRunner.topArtist(data));
    }

    @GetMapping("/live/stream")
    public SseEmitter stream() {
        return live.subscribe();
    }
}
