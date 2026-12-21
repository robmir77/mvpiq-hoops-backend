package com.mvpiq;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Read-only smoke test for the configured test datasource.
 *
 * Locally this uses MVPIQ_TEST_JDBC_URL (the isolated Neon test branch).
 * In CI it uses the ephemeral PostgreSQL service declared by backend-tests.yml.
 * It intentionally performs no schema or data changes.
 */
@QuarkusTest
class DatabaseConnectivityTest {

    @Inject
    DataSource dataSource;

    @Test
    void configuredDatasourceExecutesSelectOne() throws Exception {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery("SELECT 1")) {

            assertTrue(connection.isValid(5), "JDBC connection should be valid");
            assertTrue(resultSet.next(), "SELECT 1 should return one row");
            assertEquals(1, resultSet.getInt(1));
            assertFalse(resultSet.next(), "SELECT 1 should return exactly one row");
        }
    }
}
