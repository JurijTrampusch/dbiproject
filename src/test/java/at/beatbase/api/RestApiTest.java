package at.beatbase.api;

import at.beatbase.IntegrationTest;
import at.beatbase.core.RepositoryRegistry;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.core.Variant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Die REST-Endpunkte, die K6 und das Frontend verwenden. */
@IntegrationTest
@AutoConfigureMockMvc
class RestApiTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    RepositoryRegistry registry;

    @BeforeEach
    void seed() {
        var data = SeedDataGenerator.generate(100);
        for (Variant v : Variant.values()) {
            registry.get(v).clear();
            registry.get(v).seed(data);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"rel", "mongo", "mongo-ref"})
    void listAndDetail(String variant) throws Exception {
        mvc.perform(get("/api/{v}/playlists?size=5", variant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)));
        mvc.perform(get("/api/{v}/ops/find-filter?country=AT", variant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultCount", greaterThan(0)));
        mvc.perform(get("/api/{v}/stats/top-artists", variant))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows", hasSize(greaterThan(0))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"rel", "mongo", "mongo-ref"})
    void unknownOwnerGives400(String variant) throws Exception {
        mvc.perform(post("/api/{v}/playlists", variant).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"ownerUsername\":\"gibt-es-nicht\",\"randomTrackCount\":3}"))
                .andExpect(status().isBadRequest());
    }
}
