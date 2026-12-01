package at.beatbase.bonus.index;

import at.beatbase.mongo.embedded.PlaylistDocument;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Führt {@code explain("executionStats")} für die Benchmark-Abfragen aus und wertet den
 * Gewinnerplan aus (COLLSCAN vs. IXSCAN, untersuchte Dokumente/Schlüssel, Laufzeit).
 */
@Service
public class ExplainService {

    private final MongoTemplate mongo;

    public ExplainService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Die Abfragen, die im Index-Benchmark analysiert werden. */
    public enum NamedQuery {
        FIND_FILTER("Find b) Filter (public, AT)"),
        FIND_PROJECTION("Find c) Filter + Projektion"),
        FIND_SORTED("Find d) Filter + Projektion + Sort"),
        FIND_BY_ARTIST("Find Playlists mit Künstler X"),
        UPDATE_FILTER_SELECT("Update-Filter (owner.username)"),
        DELETE_FILTER_SELECT("Delete-Filter (trackCount < 8)");

        private final String label;

        NamedQuery(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record ExplainSummary(String query, String plan, String indexName, long nReturned,
                                 long totalKeysExamined, long totalDocsExamined, long executionTimeMillis) {

        public Map<String, Object> toMap(String mode, int scale) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("Index-Modus", mode);
            m.put("Skalierung", scale);
            m.put("Abfrage", query);
            m.put("Plan", plan);
            m.put("Index", indexName);
            m.put("nReturned", nReturned);
            m.put("keysExamined", totalKeysExamined);
            m.put("docsExamined", totalDocsExamined);
            m.put("execMs", executionTimeMillis);
            return m;
        }
    }

    public ExplainSummary explain(NamedQuery q, String country, String ownerUsername, String artistName) {
        Document find = new Document("find", PlaylistDocument.COLLECTION);
        switch (q) {
            case FIND_FILTER -> find.append("filter", publicCountry(country));
            case FIND_PROJECTION -> find.append("filter", publicCountry(country)).append("projection", projection());
            case FIND_SORTED -> find.append("filter", publicCountry(country)).append("projection", projection())
                    .append("sort", new Document("totalDurationSec", -1));
            case FIND_BY_ARTIST -> find.append("filter", new Document("tracks.artist.name", artistName));
            case UPDATE_FILTER_SELECT -> find.append("filter", new Document("owner.username", ownerUsername));
            case DELETE_FILTER_SELECT -> find.append("filter", new Document("trackCount", new Document("$lt", 8)));
        }
        Document result = mongo.executeCommand(new Document("explain", find).append("verbosity", "executionStats"));
        return summarize(q.label(), result);
    }

    private static Document publicCountry(String country) {
        return new Document("isPublic", true).append("owner.country", country);
    }

    private static Document projection() {
        return new Document("name", 1).append("owner.username", 1).append("trackCount", 1).append("totalDurationSec", 1);
    }

    static ExplainSummary summarize(String label, Document explain) {
        Document planner = explain.get("queryPlanner", Document.class);
        Document winning = planner.get("winningPlan", Document.class);
        // Ab MongoDB 7 (Slot-Based Engine) steckt der eigentliche Plan unter winningPlan.queryPlan
        if (winning.containsKey("queryPlan")) {
            winning = winning.get("queryPlan", Document.class);
        }
        List<String> stages = new ArrayList<>();
        List<String> indexNames = new ArrayList<>();
        collectStages(winning, stages, indexNames);
        Document stats = explain.get("executionStats", Document.class);
        return new ExplainSummary(label, String.join(" → ", stages),
                indexNames.isEmpty() ? "–" : String.join(", ", indexNames),
                num(stats.get("nReturned")), num(stats.get("totalKeysExamined")),
                num(stats.get("totalDocsExamined")), num(stats.get("executionTimeMillis")));
    }

    private static void collectStages(Document stage, List<String> stages, List<String> indexNames) {
        if (stage == null) {
            return;
        }
        stages.add(stage.getString("stage"));
        if (stage.containsKey("indexName")) {
            indexNames.add(stage.getString("indexName"));
        }
        collectStages(stage.get("inputStage", Document.class), stages, indexNames);
        List<Document> inputs = stage.getList("inputStages", Document.class);
        if (inputs != null) {
            inputs.forEach(s -> collectStages(s, stages, indexNames));
        }
    }

    private static long num(Object o) {
        return o == null ? 0 : ((Number) o).longValue();
    }
}
