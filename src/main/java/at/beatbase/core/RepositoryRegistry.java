package at.beatbase.core;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Sammelt alle {@link PlaylistBenchmarkRepository}-Implementierungen.
 * Sind Varianten-Profile aktiv ({@code relational}, {@code mongo-embedded}, {@code mongo-referencing}),
 * dann sind nur diese Varianten verfügbar. Ohne solche Profile sind alle drei verfügbar.
 */
@Component
public class RepositoryRegistry {

    private final Map<Variant, PlaylistBenchmarkRepository> repositories = new EnumMap<>(Variant.class);
    private final List<Variant> enabled;

    public RepositoryRegistry(List<PlaylistBenchmarkRepository> all, Environment env) {
        all.forEach(r -> repositories.put(r.variant(), r));
        List<Variant> fromProfiles = repositories.keySet().stream()
                .filter(v -> env.acceptsProfiles(Profiles.of(profileName(v))))
                .toList();
        this.enabled = fromProfiles.isEmpty() ? List.copyOf(repositories.keySet()) : fromProfiles;
    }

    private static String profileName(Variant v) {
        return switch (v) {
            case RELATIONAL -> "relational";
            case MONGO_EMBEDDED -> "mongo-embedded";
            case MONGO_REFERENCING -> "mongo-referencing";
        };
    }

    public List<Variant> enabled() {
        return enabled;
    }

    public PlaylistBenchmarkRepository get(Variant variant) {
        if (!enabled.contains(variant)) {
            throw new IllegalArgumentException("Variante " + variant.key() + " ist in diesem Profil nicht aktiv");
        }
        return repositories.get(variant);
    }

    public PlaylistBenchmarkRepository get(String key) {
        return get(Variant.fromKey(key));
    }
}
