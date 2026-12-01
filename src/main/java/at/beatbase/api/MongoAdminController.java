package at.beatbase.api;

import at.beatbase.bonus.index.ExplainService;
import at.beatbase.bonus.index.IndexMode;
import at.beatbase.bonus.schema.SchemaDemoService;
import at.beatbase.mongo.embedded.PlaylistCollectionManager;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Bonus B4/B5: Indizes und Validator zur Laufzeit an- und abschalten, explain() anzeigen. */
@RestController
@RequestMapping("/api/mongo")
public class MongoAdminController {

    private final PlaylistCollectionManager collection;
    private final ExplainService explain;
    private final SchemaDemoService schemaDemo;

    public MongoAdminController(PlaylistCollectionManager collection, ExplainService explain,
                                SchemaDemoService schemaDemo) {
        this.collection = collection;
        this.explain = explain;
        this.schemaDemo = schemaDemo;
    }

    @GetMapping("/indexes")
    public Map<String, Object> indexes() {
        return Map.of("mode", collection.getIndexMode(), "indexes", collection.indexNames());
    }

    @PutMapping("/indexes")
    public Map<String, Object> setIndexes(@RequestParam IndexMode mode) {
        collection.setIndexMode(mode);
        return indexes();
    }

    @GetMapping("/explain")
    public List<ExplainService.ExplainSummary> explain(@RequestParam(defaultValue = "AT") String country,
                                                       @RequestParam(required = false) String owner,
                                                       @RequestParam(required = false) String artist) {
        return Arrays.stream(ExplainService.NamedQuery.values())
                .map(q -> explain.explain(q, country, owner == null ? "" : owner, artist == null ? "" : artist))
                .toList();
    }

    @GetMapping("/schema")
    public Map<String, Object> schema() {
        Document options = collection.currentValidator();
        return Map.of("enabled", collection.isValidatorEnabled(),
                "validator", options.getOrDefault("validator", new Document()));
    }

    @PutMapping("/schema")
    public Map<String, Object> setSchema(@RequestParam boolean enabled) {
        collection.setValidatorEnabled(enabled);
        return schema();
    }

    @PostMapping("/schema/test")
    public List<SchemaDemoService.CaseResult> testSchema() {
        return schemaDemo.runAll();
    }
}
