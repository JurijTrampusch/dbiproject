package at.beatbase.bonus.schema;

import org.springframework.data.mongodb.core.schema.JsonSchemaObject;
import org.springframework.data.mongodb.core.schema.JsonSchemaProperty;
import org.springframework.data.mongodb.core.schema.MongoJsonSchema;

/**
 * Bonus B4: {@code $jsonSchema}-Validator für die Collection {@code playlists} (Embedded-Modell).
 *
 * <p>Geprüft werden:</p>
 * <ul>
 *   <li>Pflichtfelder: name, isPublic, createdAt, owner, tracks, trackCount, totalDurationSec</li>
 *   <li>Typen: isPublic = bool, createdAt = date, tracks = array, owner = object</li>
 *   <li>Wertebereiche: name nicht leer, trackCount ≥ 0, tracks[].durationSec &gt; 0</li>
 * </ul>
 * Felder, die hier nicht vorkommen, sind weiterhin erlaubt ({@code additionalProperties} bleibt offen).
 */
public final class PlaylistJsonSchema {

    private PlaylistJsonSchema() { }

    public static MongoJsonSchema schema() {
        JsonSchemaObject trackEntry = JsonSchemaObject.object()
                .required("position", "trackId", "title", "durationSec", "artist")
                .properties(
                        JsonSchemaProperty.int32("position").gte(1),
                        JsonSchemaProperty.int64("trackId"),
                        JsonSchemaProperty.string("title").minLength(1),
                        JsonSchemaProperty.int32("durationSec").gt(0),
                        JsonSchemaProperty.int32("releaseYear").gte(1900).lte(2100),
                        JsonSchemaProperty.object("artist")
                                .required("artistId", "name")
                                .properties(
                                        JsonSchemaProperty.int64("artistId"),
                                        JsonSchemaProperty.string("name").minLength(1),
                                        JsonSchemaProperty.string("genre")),
                        JsonSchemaProperty.date("addedAt"));

        return MongoJsonSchema.builder()
                .required("name", "isPublic", "createdAt", "owner", "tracks", "trackCount", "totalDurationSec")
                .properties(
                        JsonSchemaProperty.string("name").minLength(1).maxLength(200),
                        JsonSchemaProperty.string("description"),
                        JsonSchemaProperty.bool("isPublic"),
                        JsonSchemaProperty.date("createdAt"),
                        JsonSchemaProperty.object("owner")
                                .required("userId", "username", "country")
                                .properties(
                                        JsonSchemaProperty.int64("userId"),
                                        JsonSchemaProperty.string("username").minLength(1),
                                        JsonSchemaProperty.string("country").minLength(2).maxLength(2)),
                        JsonSchemaProperty.int32("trackCount").gte(0),
                        JsonSchemaProperty.int32("totalDurationSec").gte(0),
                        JsonSchemaProperty.array("tracks").items(trackEntry))
                .build();
    }
}
