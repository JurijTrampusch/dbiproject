package at.beatbase.mongo.referencing;

import at.beatbase.core.SeedData;
import at.beatbase.mongo.MongoConfig;
import at.beatbase.mongo.referencing.RefDocuments.ArtistDoc;
import at.beatbase.mongo.referencing.RefDocuments.PlaylistRefDoc;
import at.beatbase.mongo.referencing.RefDocuments.TrackDoc;
import at.beatbase.mongo.referencing.RefDocuments.TrackRef;
import at.beatbase.mongo.referencing.RefDocuments.UserDoc;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Seeder für das Referencing-Modell (Bonus B2), gleiche Seed-Daten wie alle anderen Varianten. */
@Component
public class RefMongoSeeder {

    static final int CHUNK_SIZE = 5_000;

    private final MongoTemplate mongo;

    public RefMongoSeeder(@Qualifier(MongoConfig.REF_TEMPLATE) MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public void seed(SeedData data) {
        insertChunked(data.users(), u -> new UserDoc(u.id(), u.username(), u.email(), u.country(), u.createdAt()),
                UserDoc.class);
        insertChunked(data.artists(), a -> new ArtistDoc(a.id(), a.name(), a.genre(), a.country()), ArtistDoc.class);
        insertChunked(data.tracks(), t -> new TrackDoc(t.id(), t.title(), t.durationSec(), t.releaseYear(), t.artistId()),
                TrackDoc.class);
        insertChunked(data.playlists(), p -> new PlaylistRefDoc(new ObjectId().toHexString(), p.name(), p.description(),
                p.isPublic(), p.createdAt(), p.ownerId(),
                p.tracks().stream().map(pt -> new TrackRef(pt.position(), pt.trackId(), pt.addedAt())).toList()),
                PlaylistRefDoc.class);
    }

    private <S, D> void insertChunked(List<S> source, Function<S, D> mapper, Class<D> type) {
        List<D> chunk = new ArrayList<>(CHUNK_SIZE);
        for (S s : source) {
            chunk.add(mapper.apply(s));
            if (chunk.size() == CHUNK_SIZE) {
                mongo.insert(chunk, type);
                chunk = new ArrayList<>(CHUNK_SIZE);
            }
        }
        if (!chunk.isEmpty()) {
            mongo.insert(chunk, type);
        }
    }

    /**
     * Collections leeren und die „Fremdschlüssel“-Indizes anlegen. Sie entsprechen den Indizes
     * und UNIQUE-Constraints im relationalen Schema, damit der Vergleich fair bleibt.
     */
    public void recreate() {
        for (String c : List.of("users", "artists", "tracks", "playlists")) {
            mongo.dropCollection(c);
            mongo.createCollection(c);
        }
        mongo.indexOps("users").ensureIndex(new Index("username", Sort.Direction.ASC).unique().named("ux_username"));
        mongo.indexOps("artists").ensureIndex(new Index("name", Sort.Direction.ASC).unique().named("ux_name"));
        mongo.indexOps("tracks").ensureIndex(new Index("artistId", Sort.Direction.ASC).named("ix_artist"));
        mongo.indexOps("playlists").ensureIndex(new Index("ownerId", Sort.Direction.ASC).named("ix_owner"));
        mongo.indexOps("playlists").ensureIndex(new Index("tracks.trackId", Sort.Direction.ASC).named("ix_track"));
    }
}
