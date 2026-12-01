package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.entity.User;
import com.microlift.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
class SchemaMigrationIT extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void migrationsBuildTheSchemaFromEmpty() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = 1", Integer.class);

        assertThat(applied).isGreaterThanOrEqualTo(1);
    }

    @Test
    void aUserCanBeStoredAndReadBack() {
        User saved = user(User.Role.DONOR);

        User found = users.findByEmail(saved.getEmail()).orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getRole()).isEqualTo(User.Role.DONOR);
        assertThat(found.getCreatedAt()).isNotNull();
        assertThat(found.toString()).doesNotContain(found.getPassword());
    }

    @Test
    void theSameEmailCannotBeStoredTwice() {
        User first = user(User.Role.DONOR);
        User duplicate = new User();
        duplicate.setEmail(first.getEmail());
        duplicate.setPassword("encoded-value");
        duplicate.setRole(User.Role.DONOR);

        assertThatThrownBy(() -> users.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseRejectsAnUnknownRole() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (email, password, role) VALUES ('root@example.com', 'x', 'ROOT')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_users_role");
    }
}
