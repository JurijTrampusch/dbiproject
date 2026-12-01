package at.beatbase;

import at.beatbase.benchmark.BenchmarkRunner;
import at.beatbase.core.Dtos;
import at.beatbase.core.Dtos.PlaylistDetail;
import at.beatbase.core.Dtos.PlaylistSummary;
import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.SeedData;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.core.Variant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Kernaussage für den fairen Vergleich: Alle drei Varianten enthalten nach dem Seeden inhaltlich
 * identische Daten und liefern für JEDE Benchmark-Operation dasselbe Ergebnis.
 * IDs unterscheiden sich zwischen den DBs und werden daher beim Vergleich ignoriert.
 */
@IntegrationTest
class VariantConsistencyTest {

    private static final int SCALE = 300;
    private static final SeedData DATA = SeedDataGenerator.generate(SCALE);

    @Autowired
    RepositoryRegistry registry;

    @BeforeEach
    void seedAll() {
        for (Variant v : Variant.values()) {
            PlaylistBenchmarkRepository repo = registry.get(v);
            repo.clear();
            repo.seed(DATA);
            repo.prepareForReads();
        }
    }

    private <T> Map<Variant, T> forAll(Function<PlaylistBenchmarkRepository, T> op) {
        Map<Variant, T> result = new EnumMap<>(Variant.class);
        for (Variant v : Variant.values()) {
            result.put(v, op.apply(registry.get(v)));
        }
        return result;
    }

    /** Inhalt einer Playlist ohne DB-spezifische IDs, als vergleichbarer String. */
    static String normalize(PlaylistDetail d) {
        String tracks = d.tracks().stream()
                .map(t -> t.position() + "|" + t.title() + "|" + t.durationSec() + "|" + t.releaseYear() + "|"
                        + t.artist().name() + "|" + t.artist().genre() + "|" + t.addedAt())
                .collect(Collectors.joining(";"));
        return String.join("#", d.name(), d.description(), String.valueOf(d.isPublic()), String.valueOf(d.createdAt()),
                d.owner().username(), d.owner().country(), String.valueOf(d.trackCount()),
                String.valueOf(d.totalDurationSec()), tracks);
    }

    static List<String> normalizeAll(List<PlaylistDetail> list) {
        return list.stream().map(VariantConsistencyTest::normalize).sorted().toList();
    }

    static List<String> normalizeSummaries(List<PlaylistSummary> list) {
        return list.stream().map(s -> s.name() + "|" + s.ownerUsername() + "|" + s.trackCount() + "|" + s.totalDurationSec())
                .sorted().toList();
    }

    private static <T> void assertAllEqual(Map<Variant, T> results) {
        T expected = results.get(Variant.RELATIONAL);
        results.forEach((v, actual) -> assertThat(actual).as("Variante %s", v).isEqualTo(expected));
    }

    @Test
    void countsAreEqual() {
        assertAllEqual(forAll(PlaylistBenchmarkRepository::count));
        assertThat(registry.get(Variant.RELATIONAL).count()).isEqualTo(SCALE);
    }

    @Test
    void findAllReturnsIdenticalContent() {
        Map<Variant, List<String>> all = forAll(r -> normalizeAll(r.findAll()));
        assertThat(all.get(Variant.RELATIONAL)).hasSize(SCALE);
        assertAllEqual(all);
    }

    @Test
    void findWithFilterReturnsIdenticalContent() {
        Map<Variant, List<String>> filtered = forAll(r -> normalizeAll(r.findPublicByCountry("AT")));
        long expected = DATA.playlists().stream()
                .filter(p -> p.isPublic() && DATA.user(p.ownerId()).country().equals("AT")).count();
        assertThat(filtered.get(Variant.RELATIONAL)).hasSize((int) expected).isNotEmpty();
        assertAllEqual(filtered);
    }

    @Test
    void projectionReturnsIdenticalContent() {
        assertAllEqual(forAll(r -> normalizeSummaries(r.findSummaries("AT"))));
    }

    @Test
    void sortedProjectionIsSortedDescendingAndIdentical() {
        Map<Variant, List<PlaylistSummary>> sorted = forAll(r -> r.findSummariesSortedByDuration("AT"));
        sorted.forEach((v, list) -> assertThat(list).as("Variante %s", v)
                .isSortedAccordingTo(Comparator.comparingInt(PlaylistSummary::totalDurationSec).reversed()));
        assertAllEqual(forAll(r -> normalizeSummaries(r.findSummariesSortedByDuration("AT"))));
    }

    @Test
    void aggregationReturnsIdenticalRanking() {
        Map<Variant, List<Dtos.ArtistRanking>> rankings = forAll(r -> r.topArtistsByCountry(10));
        assertThat(rankings.get(Variant.RELATIONAL)).isNotEmpty();
        assertAllEqual(rankings);
    }

    @Test
    void updateWithFilterChangesSamePlaylists() {
        String owner = BenchmarkRunner.topOwner(DATA);
        Map<Variant, Long> changed = forAll(r -> r.updateDescriptionByOwner(owner, "neu"));
        assertAllEqual(changed);
        assertThat(changed.get(Variant.RELATIONAL)).isPositive();
        forAll(r -> r.findAll().stream().filter(p -> p.owner().username().equals(owner)).toList())
                .forEach((v, list) -> assertThat(list).as("Variante %s", v)
                        .isNotEmpty().allSatisfy(p -> assertThat(p.description()).isEqualTo("neu")));
    }

    @Test
    void updateWithoutFilterTouchesAllPlaylists() {
        Map<Variant, Long> changed = forAll(r -> r.setPublicForAll(true));
        changed.forEach((v, n) -> assertThat(n).as("Variante %s", v).isEqualTo(SCALE));
        assertAllEqual(forAll(r -> r.findAll().stream().allMatch(PlaylistDetail::isPublic)));
    }

    @Test
    void renameArtistIsVisibleEverywhere() {
        String artist = BenchmarkRunner.topArtist(DATA);
        Map<Variant, Long> changed = forAll(r -> r.renameArtist(artist, "Renamed Artist"));
        // relational + referencing: 1 Zeile/Dokument; embedded: jede betroffene Playlist
        assertThat(changed.get(Variant.RELATIONAL)).isEqualTo(1);
        assertThat(changed.get(Variant.MONGO_REFERENCING)).isEqualTo(1);
        assertThat(changed.get(Variant.MONGO_EMBEDDED)).isGreaterThan(1);
        assertAllEqual(forAll(r -> normalizeAll(r.findAll())));
        assertThat(normalizeAll(registry.get(Variant.MONGO_EMBEDDED).findAll()))
                .anyMatch(s -> s.contains("|Renamed Artist|")).noneMatch(s -> s.contains("|" + artist + "|"));
    }

    @Test
    void deleteWithFilterRemovesSamePlaylists() {
        long expected = DATA.playlists().stream().filter(p -> p.tracks().size() < 8).count();
        Map<Variant, Long> deleted = forAll(r -> r.deleteWithFewerTracksThan(8));
        deleted.forEach((v, n) -> assertThat(n).as("Variante %s", v).isEqualTo(expected));
        assertAllEqual(forAll(r -> normalizeAll(r.findAll())));
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void crudRoundTrip(Variant variant) {
        PlaylistBenchmarkRepository repo = registry.get(variant);
        String owner = BenchmarkRunner.topOwner(DATA);
        PlaylistDetail created = repo.create(new Dtos.CreatePlaylistRequest("JUnit Mix", "Test", true, owner, 6));
        assertThat(created.trackCount()).isEqualTo(6);
        assertThat(created.tracks()).hasSize(6);
        assertThat(created.owner().username()).isEqualTo(owner);
        assertThat(created.totalDurationSec())
                .isEqualTo(created.tracks().stream().mapToInt(Dtos.TrackEntry::durationSec).sum());

        PlaylistDetail updated = repo.update(created.id(), new Dtos.UpdatePlaylistRequest("JUnit Mix 2", null, false))
                .orElseThrow();
        assertThat(updated.name()).isEqualTo("JUnit Mix 2");
        assertThat(updated.isPublic()).isFalse();
        assertThat(updated.trackCount()).isEqualTo(6);

        assertThat(repo.findById(created.id())).isPresent();
        assertThat(repo.findPage(null, 0, 5)).hasSize(5).first()
                .satisfies(s -> assertThat(s.name()).isEqualTo("JUnit Mix 2"));   // neueste zuerst
        assertThat(repo.deleteById(created.id())).isTrue();
        assertThat(repo.findById(created.id())).isEmpty();
        assertThat(repo.count()).isEqualTo(SCALE);
    }

    @ParameterizedTest
    @EnumSource(Variant.class)
    void smartPlaylistCandidatesRespectFilter(Variant variant) {
        PlaylistBenchmarkRepository repo = registry.get(variant);
        String genre = repo.genres().get(0);
        var candidates = repo.findTrackCandidates(genre, 1980, 1999, 20);
        assertThat(candidates).allSatisfy(c -> {
            assertThat(c.genre()).isEqualTo(genre);
            assertThat(c.releaseYear()).isBetween(1980, 1999);
        });
        assertThat(candidates.stream().map(Dtos.TrackCandidate::trackId).distinct().count()).isEqualTo(candidates.size());
    }
}
