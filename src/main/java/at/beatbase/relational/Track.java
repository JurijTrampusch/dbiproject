package at.beatbase.relational;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

@Entity
@Table(name = "track")
public class Track {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "track_seq")
    @SequenceGenerator(name = "track_seq", sequenceName = "track_seq", allocationSize = 1000)
    private Long id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "duration_sec", nullable = false)
    private int durationSec;

    @Column(name = "release_year", nullable = false)
    private int releaseYear;

    /** Bewusst LAZY: Der Default bei @ManyToOne wäre EAGER und würde bei jeder Abfrage mitladen. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "artist_id", nullable = false)
    private Artist artist;

    protected Track() { }

    public Track(String title, int durationSec, int releaseYear, Artist artist) {
        this.title = title;
        this.durationSec = durationSec;
        this.releaseYear = releaseYear;
        this.artist = artist;
    }

    public Long getId() { return id; }

    public String getTitle() { return title; }

    public int getDurationSec() { return durationSec; }

    public int getReleaseYear() { return releaseYear; }

    public Artist getArtist() { return artist; }
}
