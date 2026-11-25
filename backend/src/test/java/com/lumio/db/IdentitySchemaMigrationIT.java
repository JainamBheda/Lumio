package com.lumio.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Verifies that the Flyway migrations build the intended identity schema from scratch. */
@Testcontainers
class IdentitySchemaMigrationIT {

	@Container
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:18");

	private static String jdbcUrl;
	private static String username;
	private static String password;

	@BeforeAll
	static void migrateCleanDatabase() {
		jdbcUrl = postgres.getJdbcUrl();
		username = postgres.getUsername();
		password = postgres.getPassword();

		Flyway.configure()
				.dataSource(jdbcUrl, username, password)
				.locations("classpath:db/migration")
				.load()
				.migrate();
	}

	@Test
	void appliesInitialMigrationVersions() throws SQLException {
		assertThat(queryStrings("""
				SELECT version FROM flyway_schema_history
				WHERE success = true
				ORDER BY installed_rank
				""")).contains("1", "2");
	}

	@Test
	void createsOnlyTheIdentityTables() throws SQLException {
		assertThat(queryStrings("""
				SELECT table_name
				FROM information_schema.tables
				WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
				ORDER BY table_name
				""")).containsExactly("external_identities", "flyway_schema_history", "users");
	}

	@Test
	void usersTableHasUuidKeyUniqueEmailAndTimestamps() throws SQLException {
		Map<String, ColumnInfo> columns = columns("users");

		assertThat(columns.keySet()).containsExactlyInAnyOrder("id", "email", "created_at", "updated_at");
		assertThat(columns.get("id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("id").nullable()).isEqualTo("NO");
		assertThat(columns.get("id").defaultValue()).contains("gen_random_uuid()");
		assertThat(columns.get("email").dataType()).isEqualTo("text");
		assertThat(columns.get("email").nullable()).isEqualTo("NO");
		assertThat(columns.get("created_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("created_at").nullable()).isEqualTo("NO");
		assertThat(columns.get("created_at").defaultValue()).contains("now()");
		assertThat(columns.get("updated_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("updated_at").nullable()).isEqualTo("NO");
		assertThat(primaryKeyColumns("users")).containsExactly("id");
		assertThat(indexNames("users")).contains("users_email_key");
	}

	@Test
	void externalIdentitiesTableHasUuidKeyForeignKeyIndexesAndTimestamps() throws SQLException {
		Map<String, ColumnInfo> columns = columns("external_identities");

		assertThat(columns.keySet()).containsExactlyInAnyOrder(
				"id", "user_id", "provider", "subject", "created_at", "updated_at");
		assertThat(columns.get("id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("id").defaultValue()).contains("gen_random_uuid()");
		assertThat(columns.get("user_id").dataType()).isEqualTo("uuid");
		assertThat(columns.get("user_id").nullable()).isEqualTo("NO");
		assertThat(columns.get("provider").dataType()).isEqualTo("text");
		assertThat(columns.get("subject").dataType()).isEqualTo("text");
		assertThat(columns.get("created_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(columns.get("updated_at").dataType()).isEqualTo("timestamp with time zone");
		assertThat(primaryKeyColumns("external_identities")).containsExactly("id");
		assertThat(indexNames("external_identities")).contains(
				"idx_external_identities_user_id", "uq_external_identities_provider_subject");
		assertThat(queryStrings("""
				SELECT ccu.table_name
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				JOIN information_schema.constraint_column_usage ccu
				  ON ccu.constraint_name = rc.unique_constraint_name
				WHERE tc.table_schema = 'public'
				  AND ccu.table_schema = 'public'
				  AND tc.table_name = 'external_identities'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("users");
		assertThat(queryStrings("""
				SELECT rc.delete_rule
				FROM information_schema.table_constraints tc
				JOIN information_schema.referential_constraints rc
				  ON rc.constraint_name = tc.constraint_name
				WHERE tc.table_schema = 'public'
				  AND tc.table_name = 'external_identities'
				  AND tc.constraint_type = 'FOREIGN KEY'
				""")).containsExactly("CASCADE");
	}

	@Test
	void providerAndSubjectPairIsUnique() throws SQLException {
		UUID userId = UUID.randomUUID();
		String subject = "subject-" + UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "unique-" + UUID.randomUUID() + "@example.com");
			insertIdentity(connection, userId, "linkedin", subject);

			assertThatThrownBy(() -> insertIdentity(connection, userId, "linkedin", subject))
					.isInstanceOf(SQLException.class)
					.hasMessageContaining("uq_external_identities_provider_subject");
		}
	}

	@Test
	void deletingUserCascadesToExternalIdentities() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "cascade-" + UUID.randomUUID() + "@example.com");
			insertIdentity(connection, userId, "linkedin", "cascade-" + UUID.randomUUID());
			assertThat(countIdentities(connection, userId)).isEqualTo(1);

			try (PreparedStatement statement = connection.prepareStatement("DELETE FROM users WHERE id = ?")) {
				statement.setObject(1, userId);
				statement.executeUpdate();
			}

			assertThat(countIdentities(connection, userId)).isZero();
		}
	}

	@Test
	void updatedAtChangesWhenRowIsUpdated() throws SQLException {
		UUID userId = UUID.randomUUID();

		try (Connection connection = openConnection()) {
			insertUser(connection, userId, "before-" + UUID.randomUUID() + "@example.com");
			OffsetDateTime before = updatedAt(connection, userId);

			try (PreparedStatement statement = connection.prepareStatement(
					"UPDATE users SET email = ? WHERE id = ?")) {
				statement.setString(1, "after-" + UUID.randomUUID() + "@example.com");
				statement.setObject(2, userId);
				statement.executeUpdate();
			}

			assertThat(updatedAt(connection, userId)).isAfter(before);
		}
	}

	private record ColumnInfo(String dataType, String nullable, String defaultValue) {
	}

	private static Connection openConnection() throws SQLException {
		return DriverManager.getConnection(jdbcUrl, username, password);
	}

	private static List<String> queryStrings(String sql) throws SQLException {
		try (Connection connection = openConnection();
				Statement statement = connection.createStatement();
				ResultSet resultSet = statement.executeQuery(sql)) {
			List<String> values = new ArrayList<>();
			while (resultSet.next()) {
				values.add(resultSet.getString(1));
			}
			return values;
		}
	}

	private static Map<String, ColumnInfo> columns(String table) throws SQLException {
		Map<String, ColumnInfo> columns = new HashMap<>();
		try (Connection connection = openConnection();
				PreparedStatement statement = connection.prepareStatement("""
						SELECT column_name, data_type, is_nullable, column_default
						FROM information_schema.columns
						WHERE table_schema = 'public' AND table_name = ?
						""")) {
			statement.setString(1, table);
			try (ResultSet resultSet = statement.executeQuery()) {
				while (resultSet.next()) {
					columns.put(resultSet.getString("column_name"), new ColumnInfo(
							resultSet.getString("data_type"),
							resultSet.getString("is_nullable"),
							resultSet.getString("column_default")));
				}
			}
		}
		return columns;
	}

	private static List<String> primaryKeyColumns(String table) throws SQLException {
		return queryStrings("""
				SELECT kcu.column_name
				FROM information_schema.table_constraints tc
				JOIN information_schema.key_column_usage kcu
				  ON kcu.constraint_catalog = tc.constraint_catalog
				 AND kcu.constraint_schema = tc.constraint_schema
				 AND kcu.constraint_name = tc.constraint_name
				WHERE tc.table_schema = 'public'
				  AND tc.table_name = '%s'
				  AND tc.constraint_type = 'PRIMARY KEY'
				ORDER BY kcu.ordinal_position
				""".formatted(table));
	}

	private static List<String> indexNames(String table) throws SQLException {
		return queryStrings("""
				SELECT indexname
				FROM pg_indexes
				WHERE schemaname = 'public' AND tablename = '%s'
				ORDER BY indexname
				""".formatted(table));
	}

	private static void insertUser(Connection connection, UUID id, String email) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"INSERT INTO users (id, email) VALUES (?, ?)")) {
			statement.setObject(1, id);
			statement.setString(2, email);
			statement.executeUpdate();
		}
	}

	private static void insertIdentity(Connection connection, UUID userId, String provider, String subject)
			throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement("""
				INSERT INTO external_identities (user_id, provider, subject)
				VALUES (?, ?, ?)
				""")) {
			statement.setObject(1, userId);
			statement.setString(2, provider);
			statement.setString(3, subject);
			statement.executeUpdate();
		}
	}

	private static int countIdentities(Connection connection, UUID userId) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT count(*) FROM external_identities WHERE user_id = ?")) {
			statement.setObject(1, userId);
			try (ResultSet resultSet = statement.executeQuery()) {
				resultSet.next();
				return resultSet.getInt(1);
			}
		}
	}

	private static OffsetDateTime updatedAt(Connection connection, UUID userId) throws SQLException {
		try (PreparedStatement statement = connection.prepareStatement(
				"SELECT updated_at FROM users WHERE id = ?")) {
			statement.setObject(1, userId);
			try (ResultSet resultSet = statement.executeQuery()) {
				if (resultSet.next()) {
					return resultSet.getObject(1, OffsetDateTime.class);
				}
				throw new SQLException("User not found: " + userId);
			}
		}
	}

}
