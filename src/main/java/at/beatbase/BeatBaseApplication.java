package at.beatbase;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

import java.util.Arrays;

/**
 * Einstiegspunkt.
 * <ul>
 *   <li>Ohne {@code --mode}: Webserver mit REST-API und Frontend (http://localhost:8080)</li>
 *   <li>Mit {@code --mode=seed|benchmark|...}: Kommandozeilen-Lauf ohne Webserver, siehe {@link at.beatbase.cli.BeatBaseCli}</li>
 * </ul>
 */
@SpringBootApplication
public class BeatBaseApplication {

    public static void main(String[] args) {
        boolean cliMode = Arrays.stream(args).anyMatch(a -> a.startsWith("--mode="));
        new SpringApplicationBuilder(BeatBaseApplication.class)
                .web(cliMode ? WebApplicationType.NONE : WebApplicationType.SERVLET)
                .run(args);
    }
}
