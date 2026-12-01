package at.beatbase.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Reiner Unit-Test ohne Datenbank: Der Generator muss deterministisch sein (fairer Vergleich!). */
class SeedDataGeneratorTest {

    @Test
    void sameSeedProducesIdenticalData() {
        assertThat(SeedDataGenerator.generate(500)).isEqualTo(SeedDataGenerator.generate(500));
    }

    @Test
    void differentSeedProducesDifferentData() {
        assertThat(SeedDataGenerator.generate(100, 1)).isNotEqualTo(SeedDataGenerator.generate(100, 2));
    }

    @ParameterizedTest
    @ValueSource(ints = {10, 100, 1_000, 10_000})
    void quantitiesScaleProportionally(int n) {
        SeedData data = SeedDataGenerator.generate(n);
        assertThat(data.playlists()).hasSize(n);
        assertThat(data.users()).hasSize(Math.max(2, n / 5));
        assertThat(data.artists()).hasSize(Math.max(5, n / 20));
        assertThat(data.tracks()).hasSize(Math.max(30, n * 2));
        assertThat(data.playlists()).allSatisfy(p -> {
            assertThat(p.tracks()).hasSizeBetween(5, 30);
            // m:n-Schlüssel (playlist_id, track_id) muss eindeutig sein
            assertThat(p.tracks().stream().map(SeedData.PlaylistTrack::trackId).distinct().count())
                    .isEqualTo(p.tracks().size());
            assertThat(p.tracks().get(0).position()).isEqualTo(1);
        });
    }

    @Test
    void usernamesAndArtistNamesAreUnique() {
        SeedData data = SeedDataGenerator.generate(20_000);
        Set<String> users = new HashSet<>();
        data.users().forEach(u -> assertThat(users.add(u.username())).as(u.username()).isTrue());
        Set<String> artists = new HashSet<>();
        data.artists().forEach(a -> assertThat(artists.add(a.name())).as(a.name()).isTrue());
    }

    @Test
    void referencesAreValid() {
        SeedData data = SeedDataGenerator.generate(1_000);
        data.tracks().forEach(t -> assertThat(data.artist(t.artistId()).id()).isEqualTo(t.artistId()));
        data.playlists().forEach(p -> {
            assertThat(data.user(p.ownerId()).id()).isEqualTo(p.ownerId());
            p.tracks().forEach(pt -> assertThat(data.track(pt.trackId()).durationSec()).isPositive());
        });
    }
}
