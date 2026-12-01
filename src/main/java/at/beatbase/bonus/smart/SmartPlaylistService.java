package at.beatbase.bonus.smart;

import at.beatbase.core.Dtos.PlaylistDetail;
import at.beatbase.core.Dtos.TrackCandidate;
import at.beatbase.core.PlaylistBenchmarkRepository;
import at.beatbase.core.RepositoryRegistry;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Bonus B8: „Smart Playlist Generator“. Er stellt aus Genre + Jahrzehnt + Zieldauer automatisch
 * eine Playlist zusammen. Im Embedded-Modell zeigt das eine typische Schwäche: Es gibt keine
 * Track-Collection, die Tracks müssen per $unwind/$group aus allen Playlists gesammelt werden.
 */
@Service
public class SmartPlaylistService {

    private final RepositoryRegistry registry;

    public SmartPlaylistService(RepositoryRegistry registry) {
        this.registry = registry;
    }

    public record Request(String genre, Integer decade, int targetMinutes, String ownerUsername, boolean save, String name) { }

    public record Result(String variant, double queryMs, int candidateCount, int totalDurationSec,
                         List<TrackCandidate> tracks, PlaylistDetail saved) { }

    public Result generate(String variantKey, Request request) {
        PlaylistBenchmarkRepository repo = registry.get(variantKey);
        int from = request.decade() == null ? 0 : request.decade();
        int to = request.decade() == null ? 9999 : request.decade() + 9;
        int targetSec = Math.max(5, request.targetMinutes()) * 60;

        long t0 = System.nanoTime();
        List<TrackCandidate> candidates = repo.findTrackCandidates(request.genre(), from, to, 200);
        double ms = (System.nanoTime() - t0) / 1_000_000.0;

        // Greedy: Tracks hinzufügen, solange die Zieldauer nicht überschritten wird (± 2 min Toleranz)
        List<TrackCandidate> chosen = new ArrayList<>();
        int total = 0;
        for (TrackCandidate c : candidates) {
            if (total + c.durationSec() <= targetSec + 120) {
                chosen.add(c);
                total += c.durationSec();
            }
            if (total >= targetSec - 60) {
                break;
            }
        }

        PlaylistDetail saved = null;
        if (request.save() && !chosen.isEmpty()) {
            String name = request.name() != null && !request.name().isBlank() ? request.name()
                    : "Smart Mix: " + (request.genre() == null ? "Alle Genres" : request.genre())
                    + (request.decade() == null ? "" : " " + request.decade() + "er");
            saved = repo.createWithTracks(name, "Automatisch generiert (" + request.targetMinutes() + " min)", true,
                    request.ownerUsername(), chosen.stream().map(TrackCandidate::trackId).toList());
        }
        return new Result(repo.variant().key(), ms, candidates.size(), total, chosen, saved);
    }
}
