package com.example.ai_mail.service;

import java.util.Optional;
import org.neo4j.driver.Driver;
import org.neo4j.driver.Session;
import org.neo4j.driver.SessionConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class GraphSessions {
    private final Optional<Driver> driver;
    private final SessionConfig config;

    GraphSessions(Optional<Driver> driver, @Value("${spring.data.neo4j.database:}") String database) {
        this.driver = driver;
        config = database.isBlank() ? SessionConfig.defaultConfig() : SessionConfig.forDatabase(database);
    }

    Session open() {
        return driver.orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "The knowledge graph is offline.")).session(config);
    }
}
