package at.beatbase.mongo;

import com.mongodb.client.MongoClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.core.convert.DefaultMongoTypeMapper;
import org.springframework.data.mongodb.core.convert.MappingMongoConverter;

/**
 * Zwei MongoTemplates:
 * <ul>
 *   <li>{@code mongoTemplate} → Datenbank {@code beatbase} (Embedded-Modell)</li>
 *   <li>{@code refMongoTemplate} → Datenbank {@code beatbase_ref} (Referencing-Modell, Bonus)</li>
 * </ul>
 * Getrennte Datenbanken, damit beide Modelle eine Collection {@code playlists} haben können.
 */
@Configuration
public class MongoConfig {

    public static final String REF_TEMPLATE = "refMongoTemplate";

    @Bean
    @Primary
    public MongoTemplate mongoTemplate(MongoDatabaseFactory factory, MappingMongoConverter converter) {
        // Kein "_class"-Feld in jedem Dokument: spart Speicherplatz und hält den Vergleich fair
        converter.setTypeMapper(new DefaultMongoTypeMapper(null));
        return new MongoTemplate(factory, converter);
    }

    @Bean(name = REF_TEMPLATE)
    public MongoTemplate refMongoTemplate(MongoClient client, MappingMongoConverter converter,
                                          @Value("${beatbase.mongo.ref-database:beatbase_ref}") String database) {
        converter.setTypeMapper(new DefaultMongoTypeMapper(null));
        return new MongoTemplate(new SimpleMongoClientDatabaseFactory(client, database), converter);
    }
}
