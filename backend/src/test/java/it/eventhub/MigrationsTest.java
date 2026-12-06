package it.eventhub;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The test database is a brand-new Postgres container, so this proves Flyway builds the whole schema
 * from nothing: every migration applied, the tables exist, the roles are seeded.
 * Add a new V5__*.sql? Add "5" to the list below.
 */
@SpringBootTest
class MigrationsTest {

    @Autowired Flyway flyway;
    @Autowired JdbcTemplate jdbc;

    @Test
    void allMigrationsAppliedOnCleanDatabase() {
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(jdbc.queryForList(
                "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class))
                .containsExactly("1", "2", "3", "4");
    }

    @Test
    void schemaHasAllTablesAndSeededRoles() {
        Integer tables = jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.tables
                WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'""", Integer.class);
        assertThat(tables).isGreaterThanOrEqualTo(12);
        assertThat(jdbc.queryForList("SELECT name FROM roles", String.class))
                .containsExactlyInAnyOrder("USER", "ORGANIZER", "ADMIN");
    }
}
