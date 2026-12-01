package at.beatbase.mongo.referencing;

import at.beatbase.core.Dtos;
import at.beatbase.core.Dtos.ArtistRanking;
import at.beatbase.core.Dtos.CreatePlaylistRequest;
import at.beatbase.core.Dtos.PlaylistDetail;
import at.beatbase.core.Dtos.PlaylistSummary;
import at.beatbase.core.Dtos.TrackCandidate;
import at.beatbase.core.Dtos.UpdatePlaylistRequest;
import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.SeedData;
import at.beatbase.core.Variant;
import at.beatbase.mongo.MongoConfig;
import at.beatbase.mongo.embedded.MongoPlaylistRepository;
import at.beatbase.mongo.referencing.RefDocuments.ArtistDoc;
import at.beatbase.mongo.referencing.RefDocuments.PlaylistRefDoc;
import at.beatbase.mongo.referencing.RefDocuments.TrackDoc;
import at.beatbase.mongo.referencing.RefDocuments.TrackRef;
import at.beatbase.mongo.referencing.RefDocuments.UserDoc;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationOptions;
import org.springframework.data.mongodb.core.query.BasicQuery;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static at.beatbase.mongo.embedded.MongoPlaylistRepository.stage;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/**
 * Bonus B2: MongoDB mit Referencing-Modell (Datenbank {@code beatbase_ref}).
 * Für die Detailseite wird mit {@code $lookup} zusammengesetzt, also ein Join in der Datenbank.
 */
@Repository
public class RefMongoPlaylistRepository implements PlaylistBenchmarkRepository {

    private static final String PLAYLISTS = "playlists";
    private static final AggregationOptions OPTIONS = Aggregation.newAggregationOptions().allowDiskUse(true).build();

    private final MongoTemplate mongo;
    private final RefMongoSeeder seeder;

    public RefMongoPlaylistRepository(@Qualifier(MongoConfig.REF_TEMPLATE) MongoTemplate mongo, RefMongoSeeder seeder) {
        this.mongo = mongo;
        this.seeder = seeder;
    }

    @Override
    public Variant variant() {
        return Variant.MONGO_REFERENCING;
    }

    // ------------------------------------------------------------------ Verwaltung

    @Override
    public void clear() {
        seeder.recreate();
    }

    @Override
    public void seed(SeedData data) {
        seeder.seed(data);
    }

    @Override
    public long count() {
        return mongo.estimatedCount(PLAYLISTS);
    }

    @Override
    public void ping() {
        mongo.executeCommand(new Document("ping", 1));
    }

    // ------------------------------------------------------------------ Pipeline-Bausteine

    private static Document lookupOwner() {
        return new Document("$lookup", new Document("from", "users")
                .append("localField", "ownerId").append("foreignField", "_id").append("as", "owner"));
    }

    private static Document unwindOwner() {
        return new Document("$unwind", "$owner");
    }

    private static Document lookupTracks() {
        return new Document("$lookup", new Document("from", "tracks")
                .append("localField", "tracks.trackId").append("foreignField", "_id").append("as", "trackDocs"));
    }

    private static Document lookupArtists() {
        return new Document("$lookup", new Document("from", "artists")
                .append("localField", "trackDocs.artistId").append("foreignField", "_id").append("as", "artistDocs"));
    }

    /** $lookup mit Sub-Pipeline: Nur durationSec wird mitgenommen (Projektion im Join). */
    private static Document lookupTrackDurations() {
        return new Document("$lookup", new Document("from", "tracks")
                .append("localField", "tracks.trackId").append("foreignField", "_id")
                .append("pipeline", List.of(new Document("$project", new Document("durationSec", 1))))
                .append("as", "trackDocs"));
    }

    private static Document summaryProject() {
        return new Document("$project", new Document("name", 1)
                .append("ownerUsername", "$owner.username")
                .append("trackCount", new Document("$size", "$tracks"))
                .append("totalDurationSec", new Document("$sum", "$trackDocs.durationSec")));
    }

    private static Document matchPublicCountry(String country) {
        return new Document("$match", new Document("owner.country", country));
    }

    private static Aggregation pipeline(List<Document> stages) {
        List<AggregationOperation> ops = stages.stream().map(MongoPlaylistRepository::stage).toList();
        return Aggregation.newAggregation(ops).withOptions(OPTIONS);
    }

    private List<PlaylistDetail> details(List<Document> stages) {
        try (Stream<Document> stream = mongo.aggregateStream(pipeline(stages), PLAYLISTS, Document.class)) {
            return stream.map(RefMongoPlaylistRepository::toDetail).toList();
        }
    }

    private List<PlaylistSummary> summaries(List<Document> stages) {
        try (Stream<Document> stream = mongo.aggregateStream(pipeline(stages), PLAYLISTS, Document.class)) {
            return stream.map(RefMongoPlaylistRepository::toSummary).toList();
        }
    }

    // ------------------------------------------------------------------ Finds

    @Override
    public List<PlaylistDetail> findAll() {
        return details(List.of(lookupOwner(), unwindOwner(), lookupTracks(), lookupArtists()));
    }

    @Override
    public List<PlaylistDetail> findPublicByCountry(String country) {
        return details(List.of(
                new Document("$match", new Document("isPublic", true)),
                lookupOwner(), unwindOwner(), matchPublicCountry(country),
                lookupTracks(), lookupArtists()));
    }

    @Override
    public List<PlaylistSummary> findSummaries(String country) {
        return summaries(List.of(
                new Document("$match", new Document("isPublic", true)),
                lookupOwner(), unwindOwner(), matchPublicCountry(country),
                lookupTrackDurations(), summaryProject()));
    }

    @Override
    public List<PlaylistSummary> findSummariesSortedByDuration(String country) {
        return summaries(List.of(
                new Document("$match", new Document("isPublic", true)),
                lookupOwner(), unwindOwner(), matchPublicCountry(country),
                lookupTrackDurations(), summaryProject(),
                new Document("$sort", new Document("totalDurationSec", -1))));
    }

    // ------------------------------------------------------------------ Updates / Delete

    /** Zwei Schritte wie bei der SQL-Subquery: User-ID über den Unique-Index suchen, dann updateMulti. */
    @Override
    public long updateDescriptionByOwner(String username, String description) {
        UserDoc user = mongo.findOne(query(where("username").is(username)), UserDoc.class);
        if (user == null) {
            return 0;
        }
        return mongo.updateMulti(query(where("ownerId").is(user.id())), Update.update("description", description),
                PlaylistRefDoc.class).getMatchedCount();
    }

    @Override
    public long setPublicForAll(boolean value) {
        return mongo.updateMulti(new Query(), Update.update("isPublic", value), PlaylistRefDoc.class).getMatchedCount();
    }

    /** Im Referencing-Modell billig: genau EIN Dokument in {@code artists}. */
    @Override
    public long renameArtist(String oldName, String newName) {
        return mongo.updateFirst(query(where("name").is(oldName)), Update.update("name", newName), ArtistDoc.class)
                .getModifiedCount();
    }

    /** Ohne vorberechnetes trackCount: {@code $expr} mit {@code $size}. Das kann keinen Index nutzen. */
    @Override
    public long deleteWithFewerTracksThan(int minTracks) {
        Query q = new BasicQuery(new Document("$expr",
                new Document("$lt", List.of(new Document("$size", "$tracks"), minTracks))));
        return mongo.remove(q, PlaylistRefDoc.class).getDeletedCount();
    }

    // ------------------------------------------------------------------ Bonus B1: Aggregation

    /**
     * Wie im Embedded-Modell, aber mit zwei $lookup-Joins. Zur Optimierung wird zuerst nach
     * (Land, Track) gruppiert. So braucht es nur einen Lookup pro eindeutigem Track statt pro Vorkommen.
     */
    @Override
    public List<ArtistRanking> topArtistsByCountry(int limit) {
        List<Document> stages = List.of(
                new Document("$match", new Document("isPublic", true)),
                lookupOwner(), unwindOwner(),
                new Document("$unwind", "$tracks"),
                new Document("$group", new Document("_id",
                        new Document("country", "$owner.country").append("trackId", "$tracks.trackId"))
                        .append("cnt", new Document("$sum", 1))),
                new Document("$lookup", new Document("from", "tracks").append("localField", "_id.trackId")
                        .append("foreignField", "_id")
                        .append("pipeline", List.of(new Document("$project", new Document("artistId", 1))))
                        .append("as", "t")),
                new Document("$unwind", "$t"),
                new Document("$group", new Document("_id",
                        new Document("country", "$_id.country").append("artistId", "$t.artistId"))
                        .append("cnt", new Document("$sum", "$cnt"))),
                new Document("$lookup", new Document("from", "artists").append("localField", "_id.artistId")
                        .append("foreignField", "_id").append("as", "a")),
                new Document("$unwind", "$a"),
                new Document("$sort", new Document("cnt", -1).append("a.name", 1)),
                new Document("$group", new Document("_id", "$_id.country")
                        .append("top", new Document("$push", new Document("artist", "$a.name").append("cnt", "$cnt")))),
                new Document("$project", new Document("top", new Document("$slice", List.of("$top", limit)))),
                new Document("$sort", new Document("_id", 1)));
        return MongoPlaylistRepository.flattenRanking(
                mongo.aggregate(pipeline(stages), PLAYLISTS, Document.class).getMappedResults());
    }

    // ------------------------------------------------------------------ CRUD

    @Override
    public List<PlaylistSummary> findPage(String country, int page, int size) {
        List<Document> stages = new ArrayList<>();
        Document sort = new Document("$sort", new Document("createdAt", -1).append("_id", 1));
        if (country != null && !country.isBlank()) {
            stages.addAll(List.of(lookupOwner(), unwindOwner(), matchPublicCountry(country), sort));
            stages.add(new Document("$skip", page * size));
            stages.add(new Document("$limit", size));
        } else {
            // Erst sortieren und begrenzen, dann joinen: nur 'size' Lookups statt n
            stages.addAll(List.of(sort, new Document("$skip", page * size), new Document("$limit", size),
                    lookupOwner(), unwindOwner()));
        }
        stages.add(lookupTrackDurations());
        stages.add(summaryProject());
        return summaries(stages);
    }

    @Override
    public Optional<PlaylistDetail> findById(String id) {
        List<PlaylistDetail> found = details(List.of(new Document("$match", new Document("_id", toObjectId(id))),
                lookupOwner(), unwindOwner(), lookupTracks(), lookupArtists()));
        return found.stream().findFirst();
    }

    @Override
    public PlaylistDetail create(CreatePlaylistRequest request) {
        List<String> ids = findTrackCandidates(null, 0, 9999, Math.max(1, request.randomTrackCount()))
                .stream().map(TrackCandidate::trackId).toList();
        return createWithTracks(request.name(), request.description(), request.isPublic(), request.ownerUsername(), ids);
    }

    @Override
    public PlaylistDetail createWithTracks(String name, String description, boolean isPublic,
                                           String ownerUsername, List<String> trackIds) {
        UserDoc owner = mongo.findOne(query(where("username").is(ownerUsername)), UserDoc.class);
        if (owner == null) {
            throw new IllegalArgumentException("Unbekannter User: " + ownerUsername);
        }
        List<Long> ids = trackIds.stream().map(Long::parseLong).toList();
        Set<Long> existing = mongo.find(query(where("_id").in(ids)), TrackDoc.class).stream()
                .map(TrackDoc::id).collect(Collectors.toSet());
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        List<TrackRef> refs = new ArrayList<>();
        int position = 1;
        for (Long id : ids) {
            if (existing.contains(id)) {
                refs.add(new TrackRef(position++, id, now));
            }
        }
        PlaylistRefDoc doc = mongo.insert(new PlaylistRefDoc(new ObjectId().toHexString(), name, description, isPublic,
                now, owner.id(), refs));
        return findById(doc.id()).orElseThrow();
    }

    @Override
    public Optional<PlaylistDetail> update(String id, UpdatePlaylistRequest request) {
        Update update = new Update();
        if (request.name() != null) update.set("name", request.name());
        if (request.description() != null) update.set("description", request.description());
        if (request.isPublic() != null) update.set("isPublic", request.isPublic());
        if (!update.getUpdateObject().isEmpty()
                && mongo.updateFirst(query(where("_id").is(toObjectId(id))), update, PLAYLISTS).getMatchedCount() == 0) {
            return Optional.empty();
        }
        return findById(id);
    }

    @Override
    public boolean deleteById(String id) {
        return mongo.remove(query(where("_id").is(toObjectId(id))), PLAYLISTS).getDeletedCount() > 0;
    }

    // ------------------------------------------------------------------ Smart Playlist

    @Override
    public List<TrackCandidate> findTrackCandidates(String genre, int fromYear, int toYear, int limit) {
        Document filter = new Document("releaseYear", new Document("$gte", fromYear).append("$lte", toYear));
        if (genre != null && !genre.isBlank()) {
            List<Long> artistIds = mongo.find(query(where("genre").is(genre)), ArtistDoc.class)
                    .stream().map(ArtistDoc::id).toList();
            filter.append("artistId", new Document("$in", artistIds));
        }
        List<Document> stages = List.of(
                new Document("$match", filter),
                new Document("$sample", new Document("size", limit)),
                new Document("$lookup", new Document("from", "artists").append("localField", "artistId")
                        .append("foreignField", "_id").append("as", "a")),
                new Document("$unwind", "$a"));
        List<TrackCandidate> result = new ArrayList<>();
        for (Document d : mongo.aggregate(pipeline(stages), "tracks", Document.class)) {
            Document a = d.get("a", Document.class);
            result.add(new TrackCandidate(String.valueOf(num(d.get("_id"))), d.getString("title"),
                    d.getInteger("durationSec"), d.getInteger("releaseYear"), a.getString("name"), a.getString("genre")));
        }
        return result;
    }

    @Override
    public List<String> genres() {
        return mongo.findDistinct(new Query(), "genre", ArtistDoc.class, String.class).stream().sorted().toList();
    }

    // ------------------------------------------------------------------ Mapping

    static PlaylistDetail toDetail(Document d) {
        Map<Long, Document> tracks = new HashMap<>();
        for (Document t : d.getList("trackDocs", Document.class, List.of())) {
            tracks.put(num(t.get("_id")), t);
        }
        Map<Long, Document> artists = new HashMap<>();
        for (Document a : d.getList("artistDocs", Document.class, List.of())) {
            artists.put(num(a.get("_id")), a);
        }
        List<Dtos.TrackEntry> entries = new ArrayList<>();
        int total = 0;
        for (Document ref : d.getList("tracks", Document.class, List.of())) {
            Document t = tracks.get(num(ref.get("trackId")));
            if (t == null) {
                continue;   // verwaiste Referenz – in MongoDB gibt es keine Fremdschlüssel-Constraints!
            }
            Document a = artists.get(num(t.get("artistId")));
            int duration = t.getInteger("durationSec");
            total += duration;
            entries.add(new Dtos.TrackEntry(ref.getInteger("position"), String.valueOf(num(t.get("_id"))),
                    t.getString("title"), duration, t.getInteger("releaseYear"),
                    a == null ? null : new Dtos.Artist(String.valueOf(num(a.get("_id"))), a.getString("name"),
                            a.getString("genre")),
                    instant(ref.get("addedAt"))));
        }
        Document o = d.get("owner", Document.class);
        return new PlaylistDetail(d.getObjectId("_id").toHexString(), d.getString("name"), d.getString("description"),
                Boolean.TRUE.equals(d.getBoolean("isPublic")), instant(d.get("createdAt")),
                new Dtos.Owner(String.valueOf(num(o.get("_id"))), o.getString("username"), o.getString("country")),
                entries.size(), total, entries);
    }

    private static PlaylistSummary toSummary(Document d) {
        return new PlaylistSummary(d.getObjectId("_id").toHexString(), d.getString("name"), d.getString("ownerUsername"),
                ((Number) d.get("trackCount")).intValue(), ((Number) d.get("totalDurationSec")).intValue());
    }

    private static Object toObjectId(String id) {
        return ObjectId.isValid(id) ? new ObjectId(id) : id;
    }

    private static long num(Object o) {
        return ((Number) o).longValue();
    }

    private static Instant instant(Object o) {
        return o instanceof Date date ? date.toInstant() : (Instant) o;
    }
}
