package at.beatbase.core;

import net.datafaker.Faker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Erzeugt deterministische Testdaten mit Datafaker und festem Seed (42).
 *
 * <p>Mengengerüst bei n Playlists: Users = n/5, Artists = n/20, Tracks = n*2,
 * pro Playlist 5–30 verschiedene Tracks (Ø ≈ 17,5).</p>
 *
 * <p>Wichtig für die Determinismus-Garantie: Es gibt genau EINE Zufallsquelle ({@code Random(42)}),
 * und die Reihenfolge der Aufrufe ist fix. Gleiches n ergibt daher immer exakt dieselben Daten.</p>
 */
public final class SeedDataGenerator {

    public static final long DEFAULT_SEED = 42L;

    /** Gewichtete Länderliste: AT kommt in ca. 15 % der Fälle vor. */
    static final String[] COUNTRIES = {
            "AT", "AT", "AT", "DE", "DE", "DE", "DE", "DE", "CH", "CH",
            "US", "US", "US", "US", "GB", "GB", "FR", "IT", "SE", "NL"
    };

    private static final String[] PLAYLIST_MOODS = {
            "Late Night", "Morning", "Workout", "Chill", "Road Trip", "Focus", "Party",
            "Rainy Day", "Summer", "Coding", "Sunday", "Throwback", "Deep", "Happy", "Study"
    };

    private static final Instant BASE = Instant.parse("2024-01-01T00:00:00Z");
    private static final int TWO_YEARS_SEC = 2 * 365 * 24 * 3600;

    private SeedDataGenerator() { }

    public static SeedData generate(int playlistCount) {
        return generate(playlistCount, DEFAULT_SEED);
    }

    public static SeedData generate(int playlistCount, long seed) {
        if (playlistCount < 1) {
            throw new IllegalArgumentException("playlistCount muss >= 1 sein");
        }
        Random random = new Random(seed);
        Faker faker = new Faker(Locale.ENGLISH, random);

        int userCount = Math.max(2, playlistCount / 5);
        int artistCount = Math.max(5, playlistCount / 20);
        int trackCount = Math.max(30, playlistCount * 2);

        List<SeedData.User> users = generateUsers(faker, random, userCount);
        List<SeedData.Artist> artists = generateArtists(faker, random, artistCount);
        List<SeedData.Track> tracks = generateTracks(faker, random, trackCount, artistCount);
        List<SeedData.Playlist> playlists = generatePlaylists(faker, random, playlistCount, userCount, trackCount);
        return new SeedData(users, artists, tracks, playlists);
    }

    private static List<SeedData.User> generateUsers(Faker faker, Random random, int count) {
        List<SeedData.User> users = new ArrayList<>(count);
        Set<String> usedNames = new HashSet<>(count * 2);
        for (int i = 1; i <= count; i++) {
            String username = unique(usedNames, faker.internet().username().replaceAll("[^a-zA-Z0-9._]", ""));
            String email = username + "@" + faker.internet().domainName();
            String country = COUNTRIES[random.nextInt(COUNTRIES.length)];
            Instant createdAt = BASE.plusSeconds(random.nextInt(TWO_YEARS_SEC));
            users.add(new SeedData.User(i, username, email, country, createdAt));
        }
        return users;
    }

    private static List<SeedData.Artist> generateArtists(Faker faker, Random random, int count) {
        List<SeedData.Artist> artists = new ArrayList<>(count);
        Set<String> usedNames = new HashSet<>(count * 2);
        for (int i = 1; i <= count; i++) {
            String raw = switch (random.nextInt(3)) {
                case 0 -> faker.rockBand().name();
                case 1 -> faker.funnyName().name();
                default -> "The " + capitalize(faker.color().name()) + " " + capitalize(faker.animal().name()) + "s";
            };
            String name = unique(usedNames, raw);
            String genre = faker.music().genre();
            String country = COUNTRIES[random.nextInt(COUNTRIES.length)];
            artists.add(new SeedData.Artist(i, name, genre, country));
        }
        return artists;
    }

    private static List<SeedData.Track> generateTracks(Faker faker, Random random, int count, int artistCount) {
        List<SeedData.Track> tracks = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            String title = capitalize(faker.word().adjective()) + " " + capitalize(faker.word().noun());
            int duration = 90 + random.nextInt(331);          // 1:30 – 7:00 min
            int releaseYear = 1960 + random.nextInt(66);      // 1960 – 2025
            long artistId = 1 + random.nextInt(artistCount);
            tracks.add(new SeedData.Track(i, title, duration, releaseYear, artistId));
        }
        return tracks;
    }

    private static List<SeedData.Playlist> generatePlaylists(Faker faker, Random random, int count,
                                                             int userCount, int trackCount) {
        List<SeedData.Playlist> playlists = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            String name = PLAYLIST_MOODS[random.nextInt(PLAYLIST_MOODS.length)] + " " + faker.music().genre();
            String description = faker.lorem().sentence(8);
            boolean isPublic = random.nextInt(100) < 70;      // ca. 70 % öffentlich
            Instant createdAt = BASE.plusSeconds(random.nextInt(TWO_YEARS_SEC));
            long ownerId = 1 + random.nextInt(userCount);

            int size = Math.min(trackCount, 5 + random.nextInt(26));   // 5 – 30 Tracks
            LinkedHashSet<Long> trackIds = new LinkedHashSet<>(size * 2);
            while (trackIds.size() < size) {
                trackIds.add(1L + random.nextInt(trackCount));
            }
            List<SeedData.PlaylistTrack> entries = new ArrayList<>(size);
            int position = 1;
            for (Long trackId : trackIds) {
                Instant addedAt = createdAt.plusSeconds(random.nextInt(30 * 24 * 3600));
                entries.add(new SeedData.PlaylistTrack(position++, trackId, addedAt));
            }
            playlists.add(new SeedData.Playlist(i, name, description, isPublic, createdAt, ownerId, List.copyOf(entries)));
        }
        return playlists;
    }

    private static String unique(Set<String> used, String candidate) {
        String base = candidate.isBlank() ? "x" : candidate;
        String result = base;
        int suffix = 2;
        while (!used.add(result)) {
            result = base + " " + suffix++;
        }
        return result;
    }

    private static String capitalize(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
