package at.beatbase.mongo.embedded;

import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.mongo.embedded.PlaylistDocument.ArtistInfo;
import at.beatbase.mongo.embedded.PlaylistDocument.OwnerInfo;
import at.beatbase.mongo.embedded.PlaylistDocument.TrackEntry;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Seeder für das Embedded-Modell. Verwendet DIESELBEN Seed-Daten (Datafaker, Seed 42) wie der
 * relationale Seeder. Aus jeder Playlist wird ein vollständiges Dokument inklusive Owner,
 * Tracks und Artists gebaut. Die Dokumente werden in Blöcken per {@code insertMany} geschrieben.
 */
@Component
public class MongoSeeder {

    static final int CHUNK_SIZE = 2_000;

    private final MongoTemplate mongo;

    public MongoSeeder(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public SeedData seed(int playlistCount) {
        SeedData data = SeedDataGenerator.generate(playlistCount);
        seed(data);
        return data;
    }

    public void seed(SeedData data) {
        // Artist- und Owner-Infos einmal bauen und wiederverwenden (gleiche Objekte, weniger GC)
        ArtistInfo[] artists = new ArtistInfo[data.artists().size()];
        for (SeedData.Artist a : data.artists()) {
            artists[(int) a.id() - 1] = new ArtistInfo(a.id(), a.name(), a.genre());
        }
        OwnerInfo[] owners = new OwnerInfo[data.users().size()];
        for (SeedData.User u : data.users()) {
            owners[(int) u.id() - 1] = new OwnerInfo(u.id(), u.username(), u.country());
        }

        List<PlaylistDocument> chunk = new ArrayList<>(CHUNK_SIZE);
        for (SeedData.Playlist p : data.playlists()) {
            chunk.add(toDocument(data, p, owners, artists));
            if (chunk.size() == CHUNK_SIZE) {
                mongo.insert(chunk, PlaylistDocument.class);
                chunk = new ArrayList<>(CHUNK_SIZE);
            }
        }
        if (!chunk.isEmpty()) {
            mongo.insert(chunk, PlaylistDocument.class);
        }
    }

    static PlaylistDocument toDocument(SeedData data, SeedData.Playlist p, OwnerInfo[] owners, ArtistInfo[] artists) {
        List<TrackEntry> entries = new ArrayList<>(p.tracks().size());
        int total = 0;
        for (SeedData.PlaylistTrack pt : p.tracks()) {
            SeedData.Track t = data.track(pt.trackId());
            total += t.durationSec();
            entries.add(new TrackEntry(pt.position(), t.id(), t.title(), t.durationSec(), t.releaseYear(),
                    artists[(int) t.artistId() - 1], pt.addedAt()));
        }
        return new PlaylistDocument(new ObjectId().toHexString(), p.name(), p.description(), p.isPublic(),
                p.createdAt(), owners[(int) p.ownerId() - 1], total, entries.size(), entries);
    }
}
