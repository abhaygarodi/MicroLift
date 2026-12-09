package com.microlift;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.microlift.entity.User;
import com.microlift.support.IntegrationTestBase;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * The application only starts if Flyway builds the schema from nothing and Hibernate then
 * accepts it ({@code ddl-auto=validate}), so a loaded context is the main assertion here.
 */
class SchemaMigrationIT extends IntegrationTestBase {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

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
    void kycDocumentAddressesFromBeforeTheVersionedApiPointAtIt() {
        String file = "0f5c2a8e-6b1d-4c3e-9a7f-2d4b8e1c5a90";
        User old = user(User.Role.BENEFICIARY);
        User current = user(User.Role.BENEFICIARY);
        User elsewhere = user(User.Role.BENEFICIARY);
        setKycDocument(old, "http://localhost:8080/api/media/documents/" + file);
        setKycDocument(current, "http://localhost:8080/api/v1/media/documents/" + file);
        setKycDocument(elsewhere, "https://files.example/kyc/" + file);

        runMigration("db/migration/V5__api_v1_media_addresses.sql");
        runMigration("db/migration/V5__api_v1_media_addresses.sql");

        assertThat(kycDocument(old)).isEqualTo("http://localhost:8080/api/v1/media/documents/" + file);
        assertThat(kycDocument(current)).isEqualTo("http://localhost:8080/api/v1/media/documents/" + file);
        assertThat(kycDocument(elsewhere)).isEqualTo("https://files.example/kyc/" + file);
    }

    @Test
    void theDatabaseRejectsAnUnknownRole() {
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO users (email, password, role) VALUES ('root@example.com', 'x', 'ROOT')"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_users_role");
    }

    private void setKycDocument(User user, String address) {
        jdbc.update("UPDATE users SET kyc_document_url = ? WHERE id = ?", address, user.getId());
    }

    private String kycDocument(User user) {
        return jdbc.queryForObject("SELECT kyc_document_url FROM users WHERE id = ?", String.class, user.getId());
    }

    /** Runs a migration's SQL again, as Flyway would on a database that still had old rows. */
    private void runMigration(String script) {
        new ResourceDatabasePopulator(new ClassPathResource(script)).execute(dataSource);
    }
}
