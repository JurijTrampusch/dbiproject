package at.beatbase.relational;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

/**
 * Zwischentabelle der m:n-Beziehung Playlist ↔ Track als eigene Entity, weil die Beziehung
 * eigene Attribute hat (position, addedAt). Mit einem einfachen @ManyToMany ginge das nicht.
 */
@Entity
@Table(name = "playlist_track")
public class PlaylistTrack {

    @EmbeddedId
    private Id id;

    @MapsId("playlistId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "playlist_id")
    private Playlist playlist;

    @MapsId("trackId")
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "track_id")
    private Track track;

    @Column(nullable = false)
    private int position;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    protected PlaylistTrack() { }

    public PlaylistTrack(Playlist playlist, Track track, int position, Instant addedAt) {
        this.id = new Id(playlist.getId(), track.getId());
        this.playlist = playlist;
        this.track = track;
        this.position = position;
        this.addedAt = addedAt;
    }

    public Id getId() { return id; }

    public Playlist getPlaylist() { return playlist; }

    public Track getTrack() { return track; }

    public int getPosition() { return position; }

    public Instant getAddedAt() { return addedAt; }

    @Embeddable
    public static class Id implements Serializable {

        @Column(name = "playlist_id")
        private Long playlistId;

        @Column(name = "track_id")
        private Long trackId;

        protected Id() { }

        public Id(Long playlistId, Long trackId) {
            this.playlistId = playlistId;
            this.trackId = trackId;
        }

        public Long getPlaylistId() { return playlistId; }

        public Long getTrackId() { return trackId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Id other)) return false;
            return Objects.equals(playlistId, other.playlistId) && Objects.equals(trackId, other.trackId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(playlistId, trackId);
        }
    }
}
