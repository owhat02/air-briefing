package com.saeyeon.airbriefing.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * docker compose로 띄운 PostgreSQL의 테스트 전용 DB(airbriefing_test)를 쓴다.
 * 접속 계정은 DB_USERNAME / DB_PASSWORD 환경변수, 스키마는 Flyway가 만든다.
 */
@SpringBootTest
public abstract class PostgresTestBase {
    protected static final FakeSeoulApi SEOUL;

    static {
        try {
            SEOUL = new FakeSeoulApi();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv().getOrDefault(
                "TEST_DB_URL", "jdbc:postgresql://localhost:5432/airbriefing_test"));
        registry.add("report.worker.enabled", () -> "false");
        registry.add("seoul.openapi.key", () -> "test-key");
        registry.add("seoul.openapi.base-url", SEOUL::baseUrl);
    }

    @Autowired
    protected JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE snapshots RESTART IDENTITY CASCADE");
        SEOUL.reset();
    }
}
