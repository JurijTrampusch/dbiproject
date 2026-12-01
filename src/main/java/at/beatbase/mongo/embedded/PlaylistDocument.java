package at.beatbase.mongo.embedded;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * Embedded-Modell, optimiert auf die Playlist-Detailseite im Frontend:
 * EIN Dokument = EINE Detailseite. Owner, Tracks und Artists sind eingebettet, eine Detailseite
 * braucht daher genau einen Lesezugriff ohne Joins. Der Preis ist Redundanz: Artist- und
 * Owner-Daten stehen in jeder Playlist, in der sie vorkommen.
 *
 * <p>{@code totalDurationSec} und {@code trackCount} sind vorberechnet. So brauchen Filter,
 * Sortierung und Projektion keine Aggregation.</p>
 */
@Document(collection = PlaylistDocument.COLLECTION)
public record PlaylistDocument(
        @Id String id,
        String name,
        String description,
        boolean isPublic,
        Instant createdAt,
        OwnerInfo owner,
        int totalDurationSec,
        int trackCount,
        List<TrackEntry> tracks) {

    public static final String COLLECTION = "playlists";

    public record OwnerInfo(long userId, String username, String country) { }

    public record TrackEntry(int position, long trackId, String title, int durationSec, int releaseYear,
                             ArtistInfo artist, Instant addedAt) { }

    public record ArtistInfo(long artistId, String name, String genre) { }
}
