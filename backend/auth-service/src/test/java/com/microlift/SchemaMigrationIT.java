package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.entity.User;
import com.microlift.repository.UserRepository;
import com.microlift.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
@IntegrationTest
class SchemaMigrationIT {

    @Autowired
    private UserRepository users;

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
        User saved = users.save(user("store@example.com"));

        User found = users.findByEmail("store@example.com").orElseThrow();
        assertThat(found.getId()).isEqualTo(saved.getId());
        assertThat(found.getRole()).isEqualTo(User.Role.DONOR);
        assertThat(found.getCreatedAt()).isNotNull();
    }

    @Test
    void theSameEmailCannotBeStoredTwice() {
        users.saveAndFlush(user("twice@example.com"));

        assertThatThrownBy(() -> users.saveAndFlush(user("twice@example.com")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseRejectsAnUnknownRole() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (email, password, role) VALUES ('root@example.com', 'x', 'ROOT')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_users_role");
    }

    private static User user(String email) {
        User user = new User();
        user.setEmail(email);
        user.setFullName("Test User");
        user.setPassword("encoded-value");
        user.setRole(User.Role.DONOR);
        return user;
    }
}
