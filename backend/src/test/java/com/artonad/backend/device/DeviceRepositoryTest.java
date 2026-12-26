package com.artonad.backend.device;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class DeviceRepositoryTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>(
                DockerImageName.parse("postgis/postgis:18-3.6")
                    .asCompatibleSubstituteFor("postgres")
            );

    static JdbcClient jdbc;
    static DeviceRepository repository;

    @BeforeAll
    static void initializeDatabase() {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
                );

        ResourceDatabasePopulator scripts =
                new ResourceDatabasePopulator();

        scripts.addScripts(
            new ClassPathResource(
                "db/migration/V1__init_schema.sql"),
            new ClassPathResource(
                "db/migration/V2__users.sql"),
            new ClassPathResource(
                "db/migration/V3__seed_demo_users.sql"),
            new ClassPathResource(
                "db/migration/V4__seed_demo_admin.sql"),
            new ClassPathResource(
                "db/migration/V5__roles_and_response_rules.sql"),
            new ClassPathResource(
                "fixtures/dev2_domain_fixture.sql"),
            new ClassPathResource(
                "db/migration/V10__device_tokens.sql")
        );

        scripts.execute(dataSource);

        jdbc = JdbcClient.create(dataSource);
        repository = new DeviceRepository(jdbc);
    }

    @BeforeEach
    void cleanDevices() {

        jdbc.sql("DELETE FROM device_token").update();
    }

    private static long count() {

        return jdbc.sql("SELECT COUNT(*) FROM device_token")
                .query(Long.class)
                .single();
    }

    @Test
    void upsertCreatesDevice() {

        Long id = repository.upsert(10001L, "token-a", "ANDROID");

        assertNotNull(id);
        assertEquals(1L, count());
    }

    @Test
    void sameTokenReusesRowAndMovesOwner() {

        Long first = repository.upsert(10001L, "token-a", "ANDROID");
        Long second = repository.upsert(10002L, "token-a", "ANDROID");

        assertEquals(first, second);
        assertEquals(1L, count());

        Long owner = jdbc.sql("""
                SELECT user_id FROM device_token
                WHERE token = 'token-a'
                """)
                .query(Long.class)
                .single();

        assertEquals(10002L, owner);
    }

    @Test
    void deleteRemovesOnlyOwnedDevice() {

        Long id = repository.upsert(10001L, "token-a", "ANDROID");

        assertEquals(0, repository.deleteOwned(id, 10002L));
        assertEquals(1L, count());

        assertEquals(1, repository.deleteOwned(id, 10001L));
        assertEquals(0L, count());
    }

    @Test
    void rejectsUnsupportedPlatform() {

        assertThrows(
            DataIntegrityViolationException.class,
            () -> repository.upsert(10001L, "token-a", "WINDOWS")
        );
    }
}