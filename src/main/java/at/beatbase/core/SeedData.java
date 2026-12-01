package at.beatbase.core;

import java.time.Instant;
import java.util.List;

/**
 * Neutrales, DB-unabhängiges Datenmodell. Der {@link SeedDataGenerator} erzeugt es genau einmal
 * pro Skalierung, danach schreiben ALLE Varianten (relational, embedded, referencing) exakt diese
 * Daten. So ist garantiert, dass alle Datenbanken inhaltlich identische Daten enthalten.
 *
 * <p>IDs sind 1-basiert und entsprechen dem Listenindex + 1.</p>
 */
public record SeedData(List<User> users,
                       List<Artist> artists,
                       List<Track> tracks,
                       List<Playlist> playlists) {

    public record User(long id, String username, String email, String country, Instant createdAt) { }

    public record Artist(long id, String name, String genre, String country) { }

    public record Track(long id, String title, int durationSec, int releaseYear, long artistId) { }

    public record PlaylistTrack(int position, long trackId, Instant addedAt) { }

    public record Playlist(long id, String name, String description, boolean isPublic,
                           Instant createdAt, long ownerId, List<PlaylistTrack> tracks) { }

    public User user(long id) { return users.get((int) id - 1); }

    public Artist artist(long id) { return artists.get((int) id - 1); }

    public Track track(long id) { return tracks.get((int) id - 1); }

    public long playlistTrackCount() {
        return playlists.stream().mapToLong(p -> p.tracks().size()).sum();
    }

    @Override
    public String toString() {
        return "SeedData[users=%d, artists=%d, tracks=%d, playlists=%d, playlistTracks=%d]"
                .formatted(users.size(), artists.size(), tracks.size(), playlists.size(), playlistTrackCount());
    }
}
