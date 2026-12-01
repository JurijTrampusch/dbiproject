package at.beatbase.benchmark;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Exportiert Benchmark-Ergebnisse nach {@code results/}:
 * <ul>
 *   <li>{@code benchmark_<datum>.csv}: alle Kennzahlen (Trennzeichen ';', Dezimalkomma → öffnet direkt im deutschen Excel)</li>
 *   <li>{@code benchmark_<datum>.md}: Vergleichstabelle Operation | Skalierung | Relational | Mongo | Faktor</li>
 *   <li>{@code benchmark_<datum>.json} + {@code latest-<kind>.json}: Rohdaten fürs Frontend</li>
 * </ul>
 */
@Component
public class ResultExporter {

    private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
            .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter HUMAN_TS = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    private final ObjectMapper mapper;
    private final Path dir;

    public ResultExporter(ObjectMapper mapper, @Value("${beatbase.results-dir:results}") String dir) {
        this.mapper = mapper.copy().enable(SerializationFeature.INDENT_OUTPUT)
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        this.dir = Path.of(dir);
    }

    public record Files3(Path csv, Path markdown, Path json) { }

    public Files3 export(BenchmarkResult result) {
        try {
            Files.createDirectories(dir);
            String base = "benchmark_" + (result.kind().equals("crud") ? "" : result.kind() + "_")
                    + FILE_TS.format(result.startedAt())
                    + (result.label() == null || result.label().isBlank() ? "" : "_" + result.label());
            Path csv = dir.resolve(base + ".csv");
            Path md = dir.resolve(base + ".md");
            Path json = dir.resolve(base + ".json");
            Files.writeString(csv, toCsv(result), StandardCharsets.UTF_8);
            Files.writeString(md, toMarkdown(result), StandardCharsets.UTF_8);
            mapper.writeValue(json.toFile(), result);
            mapper.writeValue(dir.resolve("latest-" + result.kind() + ".json").toFile(), result);
            return new Files3(csv, md, json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Lädt das letzte Ergebnis einer Art (für das Frontend nach einem Neustart). */
    public Optional<BenchmarkResult> loadLatest(String kind) {
        Path file = dir.resolve("latest-" + kind + ".json");
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readValue(file.toFile(), BenchmarkResult.class));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    public List<String> listResultFiles() {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.startsWith("benchmark_"))
                    .sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------ CSV

    String toCsv(BenchmarkResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("Gruppe;Operation;Skalierung;Variante;Median (ms);Mittelwert (ms);Min (ms);Max (ms);StdAbw (ms);Läufe;Ergebnis-Anzahl\n");
        for (Measurement m : r.measurements()) {
            sb.append(String.join(";", m.group(), m.operation(), String.valueOf(m.scale()), m.variant(),
                    de(m.median()), de(m.mean()), de(m.min()), de(m.max()), de(m.stdDev()),
                    String.valueOf(m.samplesMs().size()), String.valueOf(m.resultCount()))).append('\n');
        }
        return sb.toString();
    }

    private static String de(double v) {
        return String.format(Locale.GERMANY, "%.3f", v);
    }

    // ------------------------------------------------------------------ Markdown

    public String toMarkdown(BenchmarkResult r) {
        StringBuilder sb = new StringBuilder();
        sb.append("# Benchmark-Ergebnis: ").append(r.kind()).append(" (").append(r.label()).append(")\n\n");
        sb.append("- Start: ").append(HUMAN_TS.format(r.startedAt())).append(", Ende: ")
                .append(HUMAN_TS.format(r.finishedAt())).append('\n');
        BenchmarkConfig c = r.config();
        if (c != null) {
            sb.append("- Skalierungen: ").append(c.scales()).append(", Läufe: ").append(c.runs())
                    .append(" (Writes: ").append(c.writeRuns()).append(", Deletes: ").append(c.deleteRuns())
                    .append("), Warm-up: ").append(c.warmupScale()).append(" Playlists, Filter-Land: ")
                    .append(c.country()).append('\n');
        }
        r.environment().forEach((k, v) -> sb.append("- ").append(k).append(": ").append(v).append('\n'));
        sb.append("\nAlle Werte: **Median in Millisekunden**. Faktor = erste Spalte / zweite Spalte ")
                .append("(> 1 → die zweite Variante ist schneller).\n\n");
        sb.append(table(r.measurements()));
        if (r.extras() != null && !r.extras().isEmpty()) {
            sb.append("\n## Details\n\n").append(extrasTable(r.extras()));
        }
        return sb.toString();
    }

    /** Pivot-Tabelle: Zeilen = (Gruppe, Operation, Skalierung), Spalten = Varianten. */
    public String table(List<Measurement> measurements) {
        Set<String> variants = new LinkedHashSet<>();
        Map<String, Map<String, Measurement>> rows = new LinkedHashMap<>();
        for (Measurement m : measurements) {
            variants.add(m.variant());
        }
        // Zeilen sortiert nach Skalierung, innerhalb in Messreihenfolge
        List<Measurement> sorted = new ArrayList<>(measurements);
        sorted.sort((a, b) -> Integer.compare(a.scale(), b.scale()));
        for (Measurement m : sorted) {
            rows.computeIfAbsent(m.group() + "|" + m.operation() + "|" + m.scale(), k -> new LinkedHashMap<>())
                    .put(m.variant(), m);
        }
        List<String> cols = new ArrayList<>(variants);
        boolean multipleGroups = measurements.stream().map(Measurement::group).distinct().count() > 1;
        StringBuilder sb = new StringBuilder();
        sb.append("| ").append(multipleGroups ? "Gruppe | " : "").append("Operation | Skalierung | ");
        cols.forEach(v -> sb.append(columnName(v)).append(" | "));
        if (cols.size() >= 2) {
            sb.append("Faktor (").append(cols.get(0)).append(" / ").append(cols.get(1)).append(") |");
        }
        sb.append('\n').append("|").append(multipleGroups ? "---|" : "").append("---|---:|");
        cols.forEach(v -> sb.append("---:|"));
        if (cols.size() >= 2) {
            sb.append("---:|");
        }
        sb.append('\n');
        for (Map<String, Measurement> row : rows.values()) {
            Measurement any = row.values().iterator().next();
            sb.append("| ").append(multipleGroups ? any.group() + " | " : "").append(any.operation()).append(" | ")
                    .append(String.format(Locale.GERMANY, "%,d", any.scale())).append(" | ");
            for (String v : cols) {
                Measurement m = row.get(v);
                sb.append(m == null ? "–" : fmt(m.median())).append(" | ");
            }
            if (cols.size() >= 2) {
                Measurement a = row.get(cols.get(0));
                Measurement b = row.get(cols.get(1));
                sb.append(a == null || b == null || b.median() == 0 ? "–"
                        : String.format(Locale.GERMANY, "%.2f×", a.median() / b.median())).append(" |");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String extrasTable(List<Map<String, Object>> extras) {
        Set<String> keys = new LinkedHashSet<>();
        extras.forEach(e -> keys.addAll(e.keySet()));
        StringBuilder sb = new StringBuilder("| ");
        keys.forEach(k -> sb.append(k).append(" | "));
        sb.append("\n|");
        keys.forEach(k -> sb.append("---|"));
        sb.append('\n');
        for (Map<String, Object> e : extras) {
            sb.append("| ");
            keys.forEach(k -> sb.append(Objects.toString(e.get(k), "")).append(" | "));
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String columnName(String variant) {
        return switch (variant) {
            case "rel" -> "Relational (ms)";
            case "mongo" -> "Mongo embedded (ms)";
            case "mongo-ref" -> "Mongo referencing (ms)";
            default -> variant + " (ms)";
        };
    }

    private static String fmt(double ms) {
        return ms < 10 ? String.format(Locale.GERMANY, "%.2f", ms) : String.format(Locale.GERMANY, "%,.1f", ms);
    }
}
