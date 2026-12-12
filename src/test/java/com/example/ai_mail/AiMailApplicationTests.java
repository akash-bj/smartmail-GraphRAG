package com.example.ai_mail;

import org.junit.jupiter.api.Test;
import org.neo4j.driver.Driver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
		"NEO4J_URI=neo4j+s://fixture.example.invalid",
		"NEO4J_USERNAME=fixture-user",
		"NEO4J_PASSWORD=fixture-value"
})
@ActiveProfiles("test")
class AiMailApplicationTests {

	@Test
	void contextLoads() {
	}

	@Test
	void bindsNeo4jEnvironmentKeys(@Autowired Environment env) {
		assertThat(env.getRequiredProperty("spring.neo4j.uri")).isEqualTo("neo4j+s://fixture.example.invalid");
		assertThat(env.getRequiredProperty("spring.neo4j.authentication.username")).isEqualTo("fixture-user");
		assertThat("fixture-value".equals(env.getRequiredProperty("spring.neo4j.authentication.password"))).isTrue();
	}

	@Test
	void usesOnlyJpaWhenNeo4jIsDisabled(@Autowired ApplicationContext context) {
		assertThat(context.getBeansOfType(Driver.class)).isEmpty();
		assertThat(context.getBeansOfType(Neo4jClient.class)).isEmpty();
		assertThat(context.getBean(PlatformTransactionManager.class)).isInstanceOf(JpaTransactionManager.class);
	}

}
