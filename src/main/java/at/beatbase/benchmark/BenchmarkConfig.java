package at.beatbase.benchmark;

import at.beatbase.core.Variant;

import java.util.List;

/**
 * Konfiguration eines Benchmark-Laufs.
 *
 * @param scales          Anzahl Playlists, z. B. 100, 1.000, 100.000
 * @param variants        zu messende Varianten
 * @param runs            gemessene Durchläufe für Finds/Updates (zusätzlich 1 verworfener Warm-up-Lauf)
 * @param writeRuns       gemessene Durchläufe für Inserts (jeweils DB vorher leeren)
 * @param deleteRuns      gemessene Durchläufe für Delete (vor jedem weiteren Lauf neu seeden, nicht gemessen)
 * @param nPlusOneMaxScale bis zu welcher Skalierung die naive N+1-Abfrage gemessen wird
 * @param warmupScale     Skalierung des globalen Warm-up-Durchgangs (JIT, Connection-Pools); 0 = aus
 * @param country         Filterwert für Find b)–d)
 * @param label           frei wählbar, z. B. "local" oder "atlas"
 */
public record BenchmarkConfig(List<Integer> scales, List<Variant> variants, int runs, int writeRuns, int deleteRuns,
                              int nPlusOneMaxScale, int warmupScale, String country, String label) {

    public static BenchmarkConfig defaults(List<Variant> variants) {
        return new BenchmarkConfig(List.of(100, 1_000, 100_000), variants, 5, 3, 3, 1_000, 1_000, "AT", "local");
    }

    public BenchmarkConfig withScales(List<Integer> s) {
        return new BenchmarkConfig(s, variants, runs, writeRuns, deleteRuns, nPlusOneMaxScale, warmupScale, country, label);
    }

    public BenchmarkConfig withVariants(List<Variant> v) {
        return new BenchmarkConfig(scales, v, runs, writeRuns, deleteRuns, nPlusOneMaxScale, warmupScale, country, label);
    }

    public BenchmarkConfig withRuns(int r, int w, int d) {
        return new BenchmarkConfig(scales, variants, r, w, d, nPlusOneMaxScale, warmupScale, country, label);
    }

    public BenchmarkConfig withWarmupScale(int w) {
        return new BenchmarkConfig(scales, variants, runs, writeRuns, deleteRuns, nPlusOneMaxScale, w, country, label);
    }

    public BenchmarkConfig withLabel(String l) {
        return new BenchmarkConfig(scales, variants, runs, writeRuns, deleteRuns, nPlusOneMaxScale, warmupScale, country, l);
    }
}
