package at.beatbase.mongo.embedded;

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
import at.beatbase.mongo.embedded.PlaylistDocument.OwnerInfo;
import at.beatbase.mongo.embedded.PlaylistDocument.TrackEntry;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.springframework.data.mongodb.core.aggregation.Aggregation.match;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.newAggregation;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.sample;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.unwind;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

/** MongoDB-Implementierung mit dem Embedded-Modell (eine Collection {@code playlists}). */
@Repository
public class MongoPlaylistRepository implements PlaylistBenchmarkRepository {

    private final MongoTemplate mongo;
    private final MongoSeeder seeder;
    private final PlaylistCollectionManager collection;

    public MongoPlaylistRepository(MongoTemplate mongo, MongoSeeder seeder, PlaylistCollectionManager collection) {
        this.mongo = mongo;
        this.seeder = seeder;
        this.collection = collection;
    }

    @Override
    public Variant variant() {
        return Variant.MONGO_EMBEDDED;
    }

    // ------------------------------------------------------------------ Verwaltung

    @Override
    public void clear() {
        collection.recreate();
    }

    @Override
    public void seed(SeedData data) {
        seeder.seed(data);
    }

    @Override
    public long count() {
        return mongo.estimatedCount(PlaylistDocument.class);
    }

    @Override
    public void ping() {
        mongo.executeCommand(new Document("ping", 1));
    }

    // ------------------------------------------------------------------ Finds

    @Override
    public List<PlaylistDetail> findAll() {
        return mongo.findAll(PlaylistDocument.class).stream().map(MongoPlaylistRepository::toDetail).toList();
    }

    @Override
    public List<PlaylistDetail> findPublicByCountry(String country) {
        return mongo.find(publicByCountry(country), PlaylistDocument.class)
                .stream().map(MongoPlaylistRepository::toDetail).toList();
    }

    @Override
    public List<PlaylistSummary> findSummaries(String country) {
        return mongo.find(summaryProjection(publicByCountry(country)), SummaryProjection.class, PlaylistDocument.COLLECTION)
                .stream().map(MongoPlaylistRepository::toSummary).toList();
    }

    @Override
    public List<PlaylistSummary> findSummariesSortedByDuration(String country) {
        Query q = summaryProjection(publicByCountry(country)).with(Sort.by(Sort.Direction.DESC, "totalDurationSec"));
        return mongo.find(q, SummaryProjection.class, PlaylistDocument.COLLECTION).stream().map(MongoPlaylistRepository::toSummary).toList();
    }

    /** Filter b), c) und d): öffentliche Playlists von Ownern aus einem Land. */
    public static Query publicByCountry(String country) {
        return query(where("isPublic").is(true).and("owner.country").is(country));
    }

    /** Projektion: Nur diese Felder werden von der DB übertragen (Query.fields().include). */
    private static Query summaryProjection(Query q) {
        q.fields().include("name", "owner.username", "trackCount", "totalDurationSec");
        return q;
    }

    /** Nur für den Index-Benchmark: Playlists, die einen bestimmten Künstler enthalten (Multikey-Index). */
    public long countByArtist(String artistName) {
        return mongo.count(query(where("tracks.artist.name").is(artistName)), PlaylistDocument.class);
    }

    // ------------------------------------------------------------------ Updates / Delete

    @Override
    public long updateDescriptionByOwner(String username, String description) {
        return mongo.updateMulti(query(where("owner.username").is(username)),
                Update.update("description", description), PlaylistDocument.class).getMatchedCount();
    }

    @Override
    public long setPublicForAll(boolean value) {
        return mongo.updateMulti(new Query(), Update.update("isPublic", value), PlaylistDocument.class)
                .getMatchedCount();
    }

    /**
     * Teuer im Embedded-Modell: Der Name steht redundant in JEDER Playlist, die einen Track des
     * Künstlers enthält. Mit arrayFilters werden alle passenden Array-Elemente in allen Dokumenten
     * geändert. Ohne Index auf tracks.artist.name braucht es dafür einen COLLSCAN.
     */
    @Override
    public long renameArtist(String oldName, String newName) {
        Update update = new Update()
                .set("tracks.$[t].artist.name", newName)
                .filterArray(where("t.artist.name").is(oldName));
        return mongo.updateMulti(query(where("tracks.artist.name").is(oldName)), update, PlaylistDocument.class)
                .getModifiedCount();
    }

    @Override
    public long deleteWithFewerTracksThan(int minTracks) {
        return mongo.remove(query(where("trackCount").lt(minTracks)), PlaylistDocument.class).getDeletedCount();
    }

    // ------------------------------------------------------------------ Bonus B1: Aggregation

    /**
     * Top-N-Künstler pro Land in öffentlichen Playlists:
     * match → unwind → group (Land, Artist) → sort → group (Land, push) → slice → sort.
     */
    @Override
    public List<ArtistRanking> topArtistsByCountry(int limit) {
        Aggregation agg = newAggregation(
                match(where("isPublic").is(true)),
                unwind("tracks"),
                stage(new Document("$group", new Document("_id",
                        new Document("country", "$owner.country").append("artist", "$tracks.artist.name"))
                        .append("cnt", new Document("$sum", 1)))),
                stage(new Document("$sort", new Document("cnt", -1).append("_id.artist", 1))),
                stage(new Document("$group", new Document("_id", "$_id.country")
                        .append("top", new Document("$push",
                                new Document("artist", "$_id.artist").append("cnt", "$cnt"))))),
                stage(new Document("$project", new Document("top", new Document("$slice", List.of("$top", limit))))),
                stage(new Document("$sort", new Document("_id", 1)))
        ).withOptions(Aggregation.newAggregationOptions().allowDiskUse(true).build());
        return flattenRanking(mongo.aggregate(agg, PlaylistDocument.COLLECTION, Document.class).getMappedResults());
    }

    /** Wandelt {_id: Land, top: [{artist, cnt}]} in flache Zeilen um (gemeinsam mit dem Referencing-Modell genutzt). */
    public static List<ArtistRanking> flattenRanking(List<Document> perCountry) {
        List<ArtistRanking> result = new ArrayList<>();
        for (Document d : perCountry) {
            String country = d.getString("_id");
            for (Document entry : d.getList("top", Document.class)) {
                result.add(new ArtistRanking(country, entry.getString("artist"), ((Number) entry.get("cnt")).longValue()));
            }
        }
        result.sort(Comparator.comparing(ArtistRanking::country)
                .thenComparing(Comparator.comparingLong(ArtistRanking::occurrences).reversed())
                .thenComparing(ArtistRanking::artistName));
        return result;
    }

    /** Roher Pipeline-Schritt, für Stufen, die mit dem Builder umständlich wären ($push mit Sub-Dokument, $slice). */
    public static AggregationOperation stage(Document stage) {
        return context -> stage;
    }

    // ------------------------------------------------------------------ CRUD

    @Override
    public List<PlaylistSummary> findPage(String country, int page, int size) {
        Query q = (country == null || country.isBlank()) ? new Query() : query(where("owner.country").is(country));
        summaryProjection(q).with(Sort.by(Sort.Direction.DESC, "createdAt")).skip((long) page * size).limit(size);
        return mongo.find(q, SummaryProjection.class, PlaylistDocument.COLLECTION).stream().map(MongoPlaylistRepository::toSummary).toList();
    }

    @Override
    public Optional<PlaylistDetail> findById(String id) {
        return Optional.ofNullable(mongo.findById(id, PlaylistDocument.class)).map(MongoPlaylistRepository::toDetail);
    }

    @Override
    public PlaylistDetail create(CreatePlaylistRequest request) {
        List<String> ids = findTrackCandidates(null, 0, 9999, Math.max(1, request.randomTrackCount()))
                .stream().map(TrackCandidate::trackId).toList();
        return createWithTracks(request.name(), request.description(), request.isPublic(), request.ownerUsername(), ids);
    }

    /**
     * Im reinen Embedded-Modell gibt es keine eigene User- oder Track-Collection. Owner- und
     * Track-Daten müssen deshalb aus bestehenden Playlists kopiert werden. Das ist eine bewusste
     * Schwäche dieses Modells.
     */
    @Override
    public PlaylistDetail createWithTracks(String name, String description, boolean isPublic,
                                           String ownerUsername, List<String> trackIds) {
        Query ownerQuery = query(where("owner.username").is(ownerUsername));
        ownerQuery.fields().include("owner");
        OwnerProjection ownerSource = mongo.findOne(ownerQuery, OwnerProjection.class, PlaylistDocument.COLLECTION);
        if (ownerSource == null) {
            throw new IllegalArgumentException("Unbekannter User (hat keine Playlist): " + ownerUsername);
        }
        OwnerInfo owner = ownerSource.owner();
        Map<Long, TrackEntry> known = loadTrackEntries(trackIds.stream().map(Long::parseLong).toList());
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        List<TrackEntry> entries = new ArrayList<>();
        int position = 1;
        int total = 0;
        for (String trackId : trackIds) {
            TrackEntry t = known.get(Long.parseLong(trackId));
            if (t == null) {
                continue;
            }
            entries.add(new TrackEntry(position++, t.trackId(), t.title(), t.durationSec(), t.releaseYear(), t.artist(), now));
            total += t.durationSec();
        }
        PlaylistDocument doc = new PlaylistDocument(new ObjectId().toHexString(), name, description, isPublic, now,
                owner, total, entries.size(), entries);
        return toDetail(mongo.insert(doc));
    }

    private Map<Long, TrackEntry> loadTrackEntries(List<Long> trackIds) {
        Aggregation agg = newAggregation(
                match(where("tracks.trackId").in(trackIds)),
                unwind("tracks"),
                match(where("tracks.trackId").in(trackIds)),
                stage(new Document("$group", new Document("_id", "$tracks.trackId")
                        .append("t", new Document("$first", "$tracks")))));
        Map<Long, TrackEntry> result = new HashMap<>();
        for (Document d : mongo.aggregate(agg, PlaylistDocument.COLLECTION, Document.class)) {
            Document t = d.get("t", Document.class);
            Document a = t.get("artist", Document.class);
            result.put(num(t.get("trackId")), new TrackEntry(0, num(t.get("trackId")), t.getString("title"),
                    t.getInteger("durationSec"), t.getInteger("releaseYear"),
                    new PlaylistDocument.ArtistInfo(num(a.get("artistId")), a.getString("name"), a.getString("genre")),
                    null));
        }
        return result;
    }

    @Override
    public Optional<PlaylistDetail> update(String id, UpdatePlaylistRequest request) {
        Update update = new Update();
        if (request.name() != null) update.set("name", request.name());
        if (request.description() != null) update.set("description", request.description());
        if (request.isPublic() != null) update.set("isPublic", request.isPublic());
        if (update.getUpdateObject().isEmpty()) {
            return findById(id);
        }
        PlaylistDocument updated = mongo.findAndModify(query(where("_id").is(id)), update,
                FindAndModifyOptions.options().returnNew(true), PlaylistDocument.class);
        return Optional.ofNullable(updated).map(MongoPlaylistRepository::toDetail);
    }

    @Override
    public boolean deleteById(String id) {
        return mongo.remove(query(where("_id").is(id)), PlaylistDocument.class).getDeletedCount() > 0;
    }

    // ------------------------------------------------------------------ Bonus: Smart Playlist

    /**
     * Track-zentrierte Abfrage im Embedded-Modell: Die Tracks liegen in den Playlists verteilt
     * und müssen per $unwind herausgelöst und per $group dedupliziert werden. Das ist deutlich
     * aufwändiger als im relationalen oder im Referencing-Modell.
     */
    @Override
    public List<TrackCandidate> findTrackCandidates(String genre, int fromYear, int toYear, int limit) {
        List<AggregationOperation> ops = new ArrayList<>();
        boolean unfiltered = (genre == null || genre.isBlank()) && fromYear <= 0 && toYear >= 9999;
        if (unfiltered) {
            ops.add(sample(Math.max(50, limit * 3L)));      // erst wenige Playlists ziehen, dann entpacken
        }
        ops.add(unwind("tracks"));
        Criteria c = where("tracks.releaseYear").gte(fromYear).lte(toYear);
        if (genre != null && !genre.isBlank()) {
            c = c.and("tracks.artist.genre").is(genre);
        }
        ops.add(match(c));
        ops.add(stage(new Document("$group", new Document("_id", "$tracks.trackId")
                .append("t", new Document("$first", "$tracks")))));
        ops.add(sample(limit));
        Aggregation agg = newAggregation(ops).withOptions(Aggregation.newAggregationOptions().allowDiskUse(true).build());
        List<TrackCandidate> result = new ArrayList<>();
        for (Document d : mongo.aggregate(agg, PlaylistDocument.COLLECTION, Document.class)) {
            Document t = d.get("t", Document.class);
            Document a = t.get("artist", Document.class);
            result.add(new TrackCandidate(String.valueOf(num(t.get("trackId"))), t.getString("title"),
                    t.getInteger("durationSec"), t.getInteger("releaseYear"), a.getString("name"), a.getString("genre")));
        }
        return result;
    }

    @Override
    public List<String> genres() {
        return mongo.findDistinct(new Query(), "tracks.artist.genre", PlaylistDocument.class, String.class)
                .stream().sorted().toList();
    }

    // ------------------------------------------------------------------ Mapping

    static PlaylistDetail toDetail(PlaylistDocument d) {
        List<Dtos.TrackEntry> tracks = d.tracks() == null ? List.of() : d.tracks().stream()
                .map(t -> new Dtos.TrackEntry(t.position(), String.valueOf(t.trackId()), t.title(), t.durationSec(),
                        t.releaseYear(), new Dtos.Artist(String.valueOf(t.artist().artistId()), t.artist().name(),
                        t.artist().genre()), t.addedAt()))
                .toList();
        OwnerInfo o = d.owner();
        return new PlaylistDetail(d.id(), d.name(), d.description(), d.isPublic(), d.createdAt(),
                new Dtos.Owner(String.valueOf(o.userId()), o.username(), o.country()),
                d.trackCount(), d.totalDurationSec(), tracks);
    }

    /**
     * Ziel-Typ der Projektion: enthält nur die projizierten Felder. Wie bei einer JPA-DTO-Projektion
     * wird damit kein vollständiges PlaylistDocument (inkl. Track-Liste) aufgebaut.
     */
    /** Projektion nur auf den eingebetteten Owner. */
    record OwnerProjection(OwnerInfo owner) { }

    record SummaryProjection(@org.springframework.data.annotation.Id String id, String name, OwnerName owner,
                             int trackCount, int totalDurationSec) {
        record OwnerName(String username) { }
    }

    private static PlaylistSummary toSummary(SummaryProjection d) {
        return new PlaylistSummary(d.id(), d.name(), d.owner() == null ? null : d.owner().username(),
                d.trackCount(), d.totalDurationSec());
    }

    static long num(Object o) {
        return ((Number) o).longValue();
    }

    static Instant instant(Object o) {
        return o instanceof Date date ? date.toInstant() : (Instant) o;
    }
}
