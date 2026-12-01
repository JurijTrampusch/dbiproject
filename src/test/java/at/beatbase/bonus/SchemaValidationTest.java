package at.beatbase.bonus;

import at.beatbase.IntegrationTest;
import at.beatbase.bonus.schema.SchemaDemoService;
import at.beatbase.core.SeedDataGenerator;
import at.beatbase.mongo.embedded.MongoPlaylistRepository;
import at.beatbase.mongo.embedded.PlaylistCollectionManager;
import at.beatbase.mongo.embedded.PlaylistDocument;
import com.mongodb.MongoWriteException;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Bonus B4: Der $jsonSchema-Validator muss ungültige Dokumente ablehnen und gültige akzeptieren. */
@IntegrationTest
class SchemaValidationTest {

    @Autowired
    PlaylistCollectionManager collection;
    @Autowired
    MongoTemplate mongo;
    @Autowired
    MongoPlaylistRepository repo;
    @Autowired
    SchemaDemoService demo;

    @BeforeEach
    void enableValidator() {
        collection.setValidatorEnabled(true);
        repo.clear();
    }

    @AfterEach
    void disableValidator() {
        collection.setValidatorEnabled(false);
    }

    static Stream<Arguments> invalidCases() {
        return SchemaDemoService.invalidCases().entrySet().stream().map(e -> Arguments.of(e.getKey(), e.getValue()));
    }

    @Test
    void validDocumentIsAccepted() {
        mongo.insert(SchemaDemoService.validDocument(), PlaylistDocument.COLLECTION);
        assertThat(mongo.getCollection(PlaylistDocument.COLLECTION).countDocuments()).isEqualTo(1);
    }

    @Test
    void generatedSeedDataPassesTheValidator() {
        repo.seed(SeedDataGenerator.generate(200));
        assertThat(repo.count()).isEqualTo(200);
    }

    /** Über Spring (MongoTemplate) wird der Treiber-Fehler in eine DataIntegrityViolationException übersetzt. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCases")
    void invalidDocumentIsRejectedViaSpring(String name, UnaryOperator<Document> breaker) {
        Document invalid = breaker.apply(SchemaDemoService.validDocument());
        assertThatThrownBy(() -> mongo.insert(invalid, PlaylistDocument.COLLECTION))
                .as(name)
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasRootCauseInstanceOf(MongoWriteException.class)
                .hasMessageContaining("Document failed validation");
    }

    /** Direkt über den Treiber kommt die rohe MongoWriteException (Fehlercode 121 = DocumentValidationFailure). */
    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidCases")
    void invalidDocumentIsRejectedByDriver(String name, UnaryOperator<Document> breaker) {
        Document invalid = breaker.apply(SchemaDemoService.validDocument());
        assertThatThrownBy(() -> mongo.getCollection(PlaylistDocument.COLLECTION).insertOne(invalid))
                .as(name)
                .isInstanceOfSatisfying(MongoWriteException.class, e -> assertThat(e.getCode()).isEqualTo(121));
    }

    @Test
    void withoutValidatorInvalidDocumentsAreAccepted() {
        collection.setValidatorEnabled(false);
        Document broken = SchemaDemoService.invalidCases().get("tracks[0].durationSec = 0")
                .apply(SchemaDemoService.validDocument());
        mongo.insert(broken, PlaylistDocument.COLLECTION);
        assertThat(mongo.getCollection(PlaylistDocument.COLLECTION).countDocuments()).isEqualTo(1);
    }

    @Test
    void validatorSurvivesClear() {
        repo.clear();
        assertThat(collection.currentValidator().get("validator", Document.class)).containsKey("$jsonSchema");
        assertThat(demo.runAll()).filteredOn(SchemaDemoService.CaseResult::rejected)
                .hasSize(SchemaDemoService.invalidCases().size());
    }
}
