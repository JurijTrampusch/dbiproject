package at.beatbase.api;

import at.beatbase.bonus.smart.SmartPlaylistService;
import at.beatbase.core.Dtos.CreatePlaylistRequest;
import at.beatbase.core.Dtos.PlaylistDetail;
import at.beatbase.core.Dtos.PlaylistSummary;
import at.beatbase.core.Dtos.UpdatePlaylistRequest;
import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * REST-API pro Variante: {@code /api/rel/...}, {@code /api/mongo/...}, {@code /api/mongo-ref/...}.
 * <ul>
 *   <li>{@code /playlists}: CRUD für das Frontend</li>
 *   <li>{@code /ops/*}: eine Benchmark-Operation pro Endpunkt (für K6). Die Antwort enthält
 *       nur Anzahl + DB-Zeit, damit nicht die JSON-Serialisierung riesiger Listen gemessen wird.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/{variant:rel|mongo|mongo-ref}")
public class PlaylistController {

    private final RepositoryRegistry registry;
    private final SmartPlaylistService smart;

    public PlaylistController(RepositoryRegistry registry, SmartPlaylistService smart) {
        this.registry = registry;
        this.smart = smart;
    }

    /** Antwort der Benchmark-Endpunkte. */
    public record OpResult(String variant, String operation, long resultCount, double dbMs) { }

    // ------------------------------------------------------------------ CRUD

    @GetMapping("/playlists")
    public List<PlaylistSummary> list(@PathVariable String variant,
                                      @RequestParam(required = false) String country,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size) {
        return repo(variant).findPage(country, page, Math.min(size, 500));
    }

    @GetMapping("/playlists/{id}")
    public ResponseEntity<PlaylistDetail> get(@PathVariable String variant, @PathVariable String id) {
        return ResponseEntity.of(repo(variant).findById(id));
    }

    @PostMapping("/playlists")
    @ResponseStatus(HttpStatus.CREATED)
    public PlaylistDetail create(@PathVariable String variant, @RequestBody CreatePlaylistRequest request) {
        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("Name darf nicht leer sein");
        }
        return repo(variant).create(request);
    }

    @PutMapping("/playlists/{id}")
    public ResponseEntity<PlaylistDetail> update(@PathVariable String variant, @PathVariable String id,
                                                 @RequestBody UpdatePlaylistRequest request) {
        return ResponseEntity.of(repo(variant).update(id, request));
    }

    @DeleteMapping("/playlists/{id}")
    public ResponseEntity<Void> delete(@PathVariable String variant, @PathVariable String id) {
        return repo(variant).deleteById(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @GetMapping("/genres")
    public List<String> genres(@PathVariable String variant) {
        return repo(variant).genres();
    }

    @GetMapping("/count")
    public Map<String, Long> count(@PathVariable String variant) {
        return Map.of("count", repo(variant).count());
    }

    // ------------------------------------------------------------------ Benchmark-Operationen (K6)

    @PostMapping("/ops/seed")
    public OpResult seed(@PathVariable String variant, @RequestParam(defaultValue = "1000") int count) {
        PlaylistBenchmarkRepository repo = repo(variant);
        SeedData data = SeedDataGenerator.generate(count);
        repo.clear();
        OpResult result = timed(variant, "seed", () -> {
            repo.seed(data);
            return data.playlists().size();
        });
        repo.prepareForReads();
        return result;
    }

    @GetMapping("/ops/find-all")
    public OpResult findAll(@PathVariable String variant) {
        return timed(variant, "find-all", () -> repo(variant).findAll().size());
    }

    @GetMapping("/ops/find-filter")
    public OpResult findFilter(@PathVariable String variant, @RequestParam(defaultValue = "AT") String country) {
        return timed(variant, "find-filter", () -> repo(variant).findPublicByCountry(country).size());
    }

    @GetMapping("/ops/find-projection")
    public OpResult findProjection(@PathVariable String variant, @RequestParam(defaultValue = "AT") String country) {
        return timed(variant, "find-projection", () -> repo(variant).findSummaries(country).size());
    }

    @GetMapping("/ops/find-sorted")
    public OpResult findSorted(@PathVariable String variant, @RequestParam(defaultValue = "AT") String country) {
        return timed(variant, "find-sorted", () -> repo(variant).findSummariesSortedByDuration(country).size());
    }

    @GetMapping("/ops/aggregation")
    public OpResult aggregation(@PathVariable String variant, @RequestParam(defaultValue = "10") int limit) {
        return timed(variant, "aggregation", () -> repo(variant).topArtistsByCountry(limit).size());
    }

    @PostMapping("/ops/update-owner")
    public OpResult updateOwner(@PathVariable String variant, @RequestParam String owner,
                                @RequestParam(defaultValue = "Updated via API") String description) {
        return timed(variant, "update-owner", () -> repo(variant).updateDescriptionByOwner(owner, description));
    }

    @PostMapping("/ops/update-all")
    public OpResult updateAll(@PathVariable String variant, @RequestParam(defaultValue = "true") boolean value) {
        return timed(variant, "update-all", () -> repo(variant).setPublicForAll(value));
    }

    @PostMapping("/ops/rename-artist")
    public OpResult renameArtist(@PathVariable String variant, @RequestParam String from, @RequestParam String to) {
        return timed(variant, "rename-artist", () -> repo(variant).renameArtist(from, to));
    }

    @PostMapping("/ops/delete-small")
    public OpResult deleteSmall(@PathVariable String variant, @RequestParam(defaultValue = "8") int minTracks) {
        return timed(variant, "delete-small", () -> repo(variant).deleteWithFewerTracksThan(minTracks));
    }

    // ------------------------------------------------------------------ Bonus

    @GetMapping("/stats/top-artists")
    public Map<String, Object> topArtists(@PathVariable String variant, @RequestParam(defaultValue = "10") int limit) {
        long t0 = System.nanoTime();
        var rows = repo(variant).topArtistsByCountry(limit);
        return Map.of("variant", variant, "dbMs", (System.nanoTime() - t0) / 1_000_000.0, "rows", rows);
    }

    @PostMapping("/smart-playlist")
    public SmartPlaylistService.Result smartPlaylist(@PathVariable String variant,
                                                     @RequestBody SmartPlaylistService.Request request) {
        return smart.generate(variant, request);
    }

    // ------------------------------------------------------------------ Helpers

    private PlaylistBenchmarkRepository repo(String variant) {
        return registry.get(variant);
    }

    private static OpResult timed(String variant, String op, LongSupplier action) {
        long t0 = System.nanoTime();
        long count = action.getAsLong();
        return new OpResult(variant, op, count, (System.nanoTime() - t0) / 1_000_000.0);
    }
}
