package at.beatbase.benchmark;

import java.util.ArrayList;
import java.util.List;

/** Gemeinsame Zeitmessung für alle Benchmarks (System.nanoTime, Warm-up wird verworfen). */
public final class Timer {

    /** Verhindert, dass der JIT Ergebnisse als „unbenutzt“ wegoptimiert. */
    @SuppressWarnings("unused")
    private static volatile long blackhole;

    private Timer() { }

    @FunctionalInterface
    public interface Action {
        /** @param iteration 0 = Warm-up (verworfen), 1..runs = gemessen */
        long run(int iteration);
    }

    public static Measurement measure(String group, String operation, int scale, String variant,
                                      int runs, boolean warmup, Action action) {
        if (warmup) {
            blackhole = action.run(0);
        }
        System.gc();
        List<Double> samples = new ArrayList<>(runs);
        long count = 0;
        for (int i = 1; i <= runs; i++) {
            long t0 = System.nanoTime();
            count = action.run(i);
            samples.add((System.nanoTime() - t0) / 1_000_000.0);
        }
        blackhole = count;
        return new Measurement(group, operation, scale, variant, samples, count);
    }

    /** Misst eine einzelne Ausführung in Millisekunden. */
    public static double once(Runnable r) {
        long t0 = System.nanoTime();
        r.run();
        return (System.nanoTime() - t0) / 1_000_000.0;
    }
}
