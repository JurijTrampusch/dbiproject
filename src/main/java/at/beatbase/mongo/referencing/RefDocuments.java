package at.beatbase.mongo.referencing;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * Bonus B2: Referencing-Modell (normalisiert wie das relationale Modell).
 * Eigene Collections für users, artists, tracks und playlists. Eine Playlist speichert nur
 * Referenzen ({@code ownerId}, {@code tracks[].trackId}).
 *
 * <p>Wir verwenden bewusst manuelle Referenzen + {@code $lookup} statt {@code @DocumentReference}:
 * {@code @DocumentReference} würde die Referenzen in Java einzeln nachladen, also wieder ein N+1-Problem.</p>
 */
public final class RefDocuments {

    private RefDocuments() { }

    @Document(collection = "users")
    public record UserDoc(@Id long id, String username, String email, String country, Instant createdAt) { }

    @Document(collection = "artists")
    public record ArtistDoc(@Id long id, String name, String genre, String country) { }

    @Document(collection = "tracks")
    public record TrackDoc(@Id long id, String title, int durationSec, int releaseYear, long artistId) { }

    @Document(collection = "playlists")
    public record PlaylistRefDoc(@Id String id, String name, String description, boolean isPublic,
                                 Instant createdAt, long ownerId, List<TrackRef> tracks) { }

    /** Die m:n-Beziehung samt Zusatzattributen (position, addedAt) als eingebettetes Array von Referenzen. */
    public record TrackRef(int position, long trackId, Instant addedAt) { }
}
