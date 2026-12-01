package at.beatbase.mongo.embedded;

import at.beatbase.bonus.index.IndexMode;
import at.beatbase.bonus.schema.PlaylistJsonSchema;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.CollectionOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexInfo;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Verwaltet die Collection {@code playlists}: Anlegen/Leeren, Indizes (Bonus B5) und
 * JSON-Schema-Validator (Bonus B4). Beide Einstellungen bleiben beim Leeren der Collection erhalten.
 */
@Component
public class PlaylistCollectionManager {

    private static final String PREFIX = "bb_";

    private final MongoTemplate mongo;
    private volatile IndexMode indexMode = IndexMode.NONE;
    private volatile boolean validatorEnabled = false;

    public PlaylistCollectionManager(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Drop + Neuanlage ist bei 100.000 Dokumenten viel schneller als deleteMany({}). */
    public void recreate() {
        mongo.dropCollection(PlaylistDocument.COLLECTION);
        CollectionOptions options = validatorEnabled
                ? CollectionOptions.empty().schema(PlaylistJsonSchema.schema()).strictValidation().failOnValidationError()
                : CollectionOptions.empty();
        mongo.createCollection(PlaylistDocument.COLLECTION, options);
        applyIndexes();
    }

    public void ensureExists() {
        if (!mongo.collectionExists(PlaylistDocument.COLLECTION)) {
            recreate();
        }
    }

    // ------------------------------------------------------------------ Indizes (Bonus B5)

    public IndexMode getIndexMode() {
        return indexMode;
    }

    public void setIndexMode(IndexMode mode) {
        this.indexMode = mode;
        ensureExists();
        applyIndexes();
    }

    private void applyIndexes() {
        IndexOperations ops = mongo.indexOps(PlaylistDocument.COLLECTION);
        for (IndexInfo info : ops.getIndexInfo()) {
            if (info.getName().startsWith(PREFIX)) {
                ops.dropIndex(info.getName());
            }
        }
        if (indexMode == IndexMode.NONE) {
            return;
        }
        ops.ensureIndex(new Index("owner.country", Sort.Direction.ASC).named(PREFIX + "country"));
        ops.ensureIndex(new Index("isPublic", Sort.Direction.ASC).named(PREFIX + "isPublic"));
        ops.ensureIndex(new Index("totalDurationSec", Sort.Direction.DESC).named(PREFIX + "duration"));
        ops.ensureIndex(new Index("trackCount", Sort.Direction.ASC).named(PREFIX + "trackCount"));
        ops.ensureIndex(new Index("owner.username", Sort.Direction.ASC).named(PREFIX + "owner"));
        // Multikey-Index: ein Indexeintrag pro Array-Element (≈ 17,5 pro Dokument)
        ops.ensureIndex(new Index("tracks.artist.name", Sort.Direction.ASC).named(PREFIX + "artistName"));
        if (indexMode == IndexMode.COMPOUND) {
            // ESR-Regel: Equality (country, isPublic) → Sort (totalDurationSec) → Range
            ops.ensureIndex(new Index()
                    .on("owner.country", Sort.Direction.ASC)
                    .on("isPublic", Sort.Direction.ASC)
                    .on("totalDurationSec", Sort.Direction.DESC)
                    .named(PREFIX + "esr_country_public_duration"));
        }
    }

    public List<String> indexNames() {
        return mongo.indexOps(PlaylistDocument.COLLECTION).getIndexInfo().stream().map(IndexInfo::getName).toList();
    }

    // ------------------------------------------------------------------ Validator (Bonus B4)

    public boolean isValidatorEnabled() {
        return validatorEnabled;
    }

    /** Schaltet den Validator per {@code collMod} um, ohne die Daten zu löschen. */
    public void setValidatorEnabled(boolean enabled) {
        this.validatorEnabled = enabled;
        ensureExists();
        Document validator = enabled ? PlaylistJsonSchema.schema().toDocument() : new Document();
        mongo.executeCommand(new Document("collMod", PlaylistDocument.COLLECTION)
                .append("validator", validator)
                .append("validationLevel", enabled ? "strict" : "off")
                .append("validationAction", "error"));
    }

    /** Liest den aktuell in MongoDB hinterlegten Validator (zur Kontrolle). */
    public Document currentValidator() {
        Document result = mongo.executeCommand(new Document("listCollections", 1)
                .append("filter", new Document("name", PlaylistDocument.COLLECTION)));
        @SuppressWarnings("unchecked")
        List<Document> batch = (List<Document>) ((Document) result.get("cursor")).get("firstBatch");
        if (batch.isEmpty()) {
            return new Document();
        }
        Document options = batch.get(0).get("options", Document.class);
        return options == null ? new Document() : options;
    }
}
