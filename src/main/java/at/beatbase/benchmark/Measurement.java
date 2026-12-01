package at.beatbase.benchmark;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.ArrayList;
import java.util.List;

/**
 * Messergebnis einer Operation für eine Variante und eine Skalierung.
 *
 * @param group     z. B. "crud", "index:NONE", "schema:on". Damit lassen sich Bonus-Messungen trennen.
 * @param operation Name der Operation (Label)
 * @param variant   Varianten-Key (rel, mongo, mongo-ref)
 * @param samplesMs alle gemessenen Laufzeiten in ms (Warm-up bereits verworfen)
 * @param resultCount Anzahl gelesener/geänderter Datensätze (Plausibilitätskontrolle)
 */
@JsonIgnoreProperties(value = {"median", "mean", "min", "max", "stdDev"}, allowGetters = true)
public record Measurement(String group, String operation, int scale, String variant,
                          List<Double> samplesMs, long resultCount) {

    @JsonProperty
    public double median() {
        List<Double> sorted = new ArrayList<>(samplesMs);
        sorted.sort(Double::compare);
        int n = sorted.size();
        if (n == 0) return Double.NaN;
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    @JsonProperty
    public double mean() {
        return samplesMs.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
    }

    @JsonProperty
    public double min() {
        return samplesMs.stream().mapToDouble(Double::doubleValue).min().orElse(Double.NaN);
    }

    @JsonProperty
    public double max() {
        return samplesMs.stream().mapToDouble(Double::doubleValue).max().orElse(Double.NaN);
    }

    @JsonProperty
    public double stdDev() {
        double mean = mean();
        return Math.sqrt(samplesMs.stream().mapToDouble(s -> (s - mean) * (s - mean)).average().orElse(0));
    }
}
