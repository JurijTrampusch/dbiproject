package at.beatbase.benchmark;

import org.bson.Document;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Sammelt Umgebungsinfos für den Report, damit die Messwerte einordenbar sind. */
@Component
public class EnvironmentInfo {

    private final JdbcTemplate jdbc;
    private final MongoTemplate mongo;
    private final String mongoUri;

    public EnvironmentInfo(JdbcTemplate jdbc, MongoTemplate mongo,
                           @Value("${spring.data.mongodb.uri:}") String mongoUri) {
        this.jdbc = jdbc;
        this.mongo = mongo;
        this.mongoUri = mongoUri;
    }

    public Map<String, String> collect() {
        Map<String, String> env = new LinkedHashMap<>();
        Runtime rt = Runtime.getRuntime();
        env.put("java", System.getProperty("java.vendor") + " " + System.getProperty("java.version"));
        env.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        env.put("cpus", String.valueOf(rt.availableProcessors()));
        env.put("maxHeapMb", String.valueOf(rt.maxMemory() / 1024 / 1024));
        try {
            env.put("postgres", jdbc.queryForObject("SHOW server_version", String.class));
        } catch (Exception e) {
            env.put("postgres", "n/a (" + e.getClass().getSimpleName() + ")");
        }
        try {
            Document info = mongo.executeCommand(new Document("buildInfo", 1));
            env.put("mongodb", info.getString("version"));
        } catch (Exception e) {
            env.put("mongodb", "n/a (" + e.getClass().getSimpleName() + ")");
        }
        env.put("mongoHost", maskedHost(mongoUri));
        return env;
    }

    /** Nur Host anzeigen, niemals Zugangsdaten. */
    static String maskedHost(String uri) {
        if (uri == null || uri.isBlank()) {
            return "n/a";
        }
        String rest = uri.replaceFirst("^mongodb(\\+srv)?://", "");
        int at = rest.lastIndexOf('@');
        if (at >= 0) {
            rest = rest.substring(at + 1);
        }
        int slash = rest.indexOf('/');
        return slash >= 0 ? rest.substring(0, slash) : rest;
    }
}
