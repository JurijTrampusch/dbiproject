package at.beatbase.bonus.schema;

import at.beatbase.mongo.embedded.PlaylistDocument;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Bonus B4: Demonstriert den Validator. Es werden absichtlich ungültige Dokumente eingefügt,
 * die MongoDB ablehnen muss (wird in JUnit-Tests und im Frontend verwendet).
 */
@Service
public class SchemaDemoService {

    private final MongoTemplate mongo;

    public SchemaDemoService(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public record CaseResult(String testCase, boolean rejected, String exception, String message) { }

    /** Ein gültiges Dokument als Ausgangspunkt, das jeweils gezielt kaputt gemacht wird. */
    public static Document validDocument() {
        Document artist = new Document("artistId", 1L).append("name", "Synthwave Kid").append("genre", "Electronic");
        Document track = new Document("position", 1).append("trackId", 501L).append("title", "Neon Rain")
                .append("durationSec", 241).append("releaseYear", 2021).append("artist", artist)
                .append("addedAt", new Date());
        return new Document("name", "Schema Test").append("description", "valid")
                .append("isPublic", true).append("createdAt", new Date())
                .append("owner", new Document("userId", 17L).append("username", "maxi").append("country", "AT"))
                .append("totalDurationSec", 241).append("trackCount", 1)
                .append("tracks", new ArrayList<>(List.of(track)));
    }

    public static Map<String, UnaryOperator<Document>> invalidCases() {
        Map<String, UnaryOperator<Document>> cases = new LinkedHashMap<>();
        cases.put("Pflichtfeld 'name' fehlt", d -> { d.remove("name"); return d; });
        cases.put("'name' ist leer", d -> d.append("name", ""));
        cases.put("'isPublic' ist ein String statt bool", d -> d.append("isPublic", "ja"));
        cases.put("'createdAt' ist ein String statt date", d -> d.append("createdAt", "2026-11-30"));
        cases.put("'tracks' ist kein Array", d -> d.append("tracks", "Neon Rain"));
        cases.put("tracks[0].durationSec = 0", d -> {
            d.getList("tracks", Document.class).get(0).append("durationSec", 0);
            return d;
        });
        cases.put("tracks[0].durationSec negativ", d -> {
            d.getList("tracks", Document.class).get(0).append("durationSec", -5);
            return d;
        });
        cases.put("owner.country hat 3 Zeichen", d -> {
            d.get("owner", Document.class).append("country", "AUT");
            return d;
        });
        cases.put("'trackCount' negativ", d -> d.append("trackCount", -1));
        return cases;
    }

    /** Fügt das gültige und alle ungültigen Dokumente ein und räumt danach wieder auf. */
    public List<CaseResult> runAll() {
        List<CaseResult> results = new ArrayList<>();
        results.add(tryInsert("Gültiges Dokument (Kontrolle)", validDocument()));
        invalidCases().forEach((name, breaker) -> results.add(tryInsert(name, breaker.apply(validDocument()))));
        return results;
    }

    private CaseResult tryInsert(String name, Document doc) {
        try {
            Document inserted = mongo.insert(doc, PlaylistDocument.COLLECTION);
            mongo.getCollection(PlaylistDocument.COLLECTION).deleteOne(new Document("_id", inserted.get("_id")));
            return new CaseResult(name, false, null, "akzeptiert");
        } catch (DataAccessException e) {
            Throwable root = e.getMostSpecificCause();
            return new CaseResult(name, true, e.getClass().getSimpleName() + " / " + root.getClass().getSimpleName(),
                    shorten(root.getMessage()));
        }
    }

    private static String shorten(String s) {
        return s == null ? "" : s.length() > 300 ? s.substring(0, 300) + "…" : s;
    }
}
