package at.beatbase.bonus.live;

import com.mongodb.client.MongoChangeStreamCursor;
import com.mongodb.client.MongoClient;
import com.mongodb.client.model.Aggregates;
import com.mongodb.client.model.Projections;
import com.mongodb.client.model.changestream.ChangeStreamDocument;
import jakarta.annotation.PreDestroy;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bonus B8: Live-Dashboard mit MongoDB Change Streams + Server-Sent Events.
 *
 * <p>Ein Hintergrund-Thread beobachtet ALLE Änderungen im Cluster ({@code client.watch()}).
 * Es werden nur Zähler pro Collection und Operationstyp geführt, nicht die Dokumente selbst
 * (per $project ausgefiltert). Bei 100.000 Inserts würden sonst 100.000 komplette Dokumente
 * übertragen. Einmal pro Sekunde gehen die Zähler per SSE an alle Browser.
 * Zusätzlich werden Benchmark-Fortschrittsmeldungen über denselben Kanal gesendet.</p>
 *
 * <p>Change Streams brauchen ein Replica-Set. Deshalb startet MongoDB in docker-compose mit
 * {@code --replSet rs0}. MongoDB Atlas ist immer ein Replica-Set.</p>
 */
@Service
public class LiveEventService {

    private static final Logger log = LoggerFactory.getLogger(LiveEventService.class);

    private final MongoClient client;
    private final boolean enabled;
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final Map<String, AtomicLong> window = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> totals = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "live-sse");
        t.setDaemon(true);
        return t;
    });
    private volatile boolean running = true;
    private volatile String status = "nicht gestartet";
    private Thread watcher;

    public LiveEventService(MongoClient client, @Value("${beatbase.live.enabled:true}") boolean enabled) {
        this.client = client;
        this.enabled = enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start(ApplicationReadyEvent event) {
        if (event.getSpringApplication().getWebApplicationType() == WebApplicationType.NONE) {
            status = "CLI-Modus";
            return;
        }
        if (!enabled) {
            status = "deaktiviert";
            return;
        }
        watcher = new Thread(this::watchLoop, "change-stream-watcher");
        watcher.setDaemon(true);
        watcher.start();
        scheduler.scheduleAtFixedRate(this::flush, 1, 1, TimeUnit.SECONDS);
    }

    private void watchLoop() {
        while (running) {
            try (MongoChangeStreamCursor<ChangeStreamDocument<Document>> cursor = client
                    .watch(List.of(Aggregates.project(Projections.include("operationType", "ns"))))
                    .cursor()) {
                status = "aktiv";
                log.info("Change Stream gestartet");
                while (running) {
                    ChangeStreamDocument<Document> event = cursor.tryNext();
                    if (event == null) {
                        continue;
                    }
                    String ns = event.getNamespace() == null ? "?" : event.getNamespace().getFullName();
                    String key = ns + "|" + event.getOperationTypeString();
                    window.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
                    totals.computeIfAbsent(key, k -> new AtomicLong()).incrementAndGet();
                }
            } catch (Exception e) {
                status = "nicht verfügbar: " + e.getMessage();
                log.warn("Change Stream nicht verfügbar (läuft MongoDB als Replica-Set?): {}", e.getMessage());
                sleepQuietly(10_000);
            }
        }
    }

    private void flush() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("time", Instant.now().toString());
        payload.put("status", status);
        payload.put("perSecond", snapshot(window, true));
        payload.put("totals", snapshot(totals, false));
        send("stats", payload);
    }

    private static Map<String, Long> snapshot(Map<String, AtomicLong> map, boolean reset) {
        Map<String, Long> result = new LinkedHashMap<>();
        map.forEach((k, v) -> result.put(k, reset ? v.getAndSet(0) : v.get()));
        return result;
    }

    /** Für Benchmark-Fortschritt u. Ä. */
    public void publish(String type, Object payload) {
        send(type, payload);
    }

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        return emitter;
    }

    private void send(String type, Object payload) {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(type).data(payload));
            } catch (IOException | IllegalStateException e) {
                emitters.remove(emitter);
            }
        }
    }

    public String status() {
        return status;
    }

    @PreDestroy
    public void stop() {
        running = false;
        scheduler.shutdownNow();
        if (watcher != null) {
            watcher.interrupt();
        }
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
