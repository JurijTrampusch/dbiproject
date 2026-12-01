package at.beatbase.benchmark;

/** Callback für den Fortschritt (Konsole, REST-Status, Live-Dashboard per SSE). */
public interface ProgressListener {

    void log(String message);

    default void measured(Measurement measurement) { }

    default void progress(int done, int total) { }

    ProgressListener NONE = message -> { };
}
