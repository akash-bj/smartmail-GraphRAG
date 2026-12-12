package com.example.ai_mail.config;

import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.neo4j.core.DatabaseSelectionProvider;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.util.List;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.neo4j.enabled", havingValue = "true")
public class Neo4jSchemaConfig {
    @Bean(destroyMethod = "close")
    Driver graphDriver(@Value("${spring.neo4j.uri}") String uri,
                       @Value("${spring.neo4j.authentication.username}") String username,
                       @Value("${spring.neo4j.authentication.password}") String password) {
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Neo4j requires NEO4J_USERNAME and NEO4J_PASSWORD.");
        }
        return GraphDatabase.driver(uri, AuthTokens.basic(username, password));
    }

    @Bean
    Neo4jClient neo4jClient(Driver driver, @Value("${spring.data.neo4j.database:}") String database,
                            @Value("${app.embedding.dimensions}") int dimensions) {
        if (dimensions < 1 || dimensions > 4096) {
            throw new IllegalArgumentException("Embedding dimensions must be between 1 and 4096.");
        }
        var selection = database.isBlank() ? DatabaseSelectionProvider.getDefaultSelectionProvider()
                : DatabaseSelectionProvider.createStaticDatabaseSelectionProvider(database);
        Neo4jClient client = Neo4jClient.create(driver, selection);
        for (String constraint : List.of(
                "person_email IF NOT EXISTS FOR (n:Person) REQUIRE n.email",
                "email_message_id IF NOT EXISTS FOR (n:Email) REQUIRE n.messageId",
                "thread_id IF NOT EXISTS FOR (n:Thread) REQUIRE n.threadId",
                "topic_key IF NOT EXISTS FOR (n:Topic) REQUIRE n.key",
                "action_item_id IF NOT EXISTS FOR (n:ActionItem) REQUIRE n.taskId",
                "calendar_lock IF NOT EXISTS FOR (n:CalendarLock) REQUIRE n.name",
                "meeting_id IF NOT EXISTS FOR (n:Meeting) REQUIRE n.meetingId")) {
            client.query("CREATE CONSTRAINT " + constraint + " IS UNIQUE").run();
        }
        client.query("""
                CREATE VECTOR INDEX email_embedding_index IF NOT EXISTS
                FOR (e:Email) ON e.embedding
                OPTIONS {indexConfig: {`vector.dimensions`: %d, `vector.similarity_function`: 'cosine'}}
                """.formatted(dimensions)).run();
        // IF NOT EXISTS also succeeds for a conflicting pre-existing index.
        boolean compatible = client.query("""
                SHOW VECTOR INDEXES YIELD name, labelsOrTypes, properties, options
                WHERE name = 'email_embedding_index'
                RETURN labelsOrTypes = ['Email'] AND properties = ['embedding']
                   AND options.indexConfig.`vector.dimensions` = $dimensions
                   AND toLower(options.indexConfig.`vector.similarity_function`) = 'cosine' AS compatible
                """).bind(dimensions).to("dimensions").fetchAs(Boolean.class).one().orElse(false);
        if (!compatible) {
            throw new IllegalStateException("email_embedding_index does not match the configured embedding dimensions and schema.");
        }
        return client;
    }
}
