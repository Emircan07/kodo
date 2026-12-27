package com.tradeBot.trader.config;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * Everything the app needs on the user's own computer, kept in one folder: the PostgreSQL files,
 * its password and the key that encrypts the saved exchange keys.
 */
@Slf4j
public final class LocalRuntime implements AutoCloseable {

    private static final String DATABASE = "kodo";

    private final EmbeddedPostgres postgres;
    private final Map<String, Object> properties;

    private LocalRuntime(EmbeddedPostgres postgres, Map<String, Object> properties) {
        this.postgres = postgres;
        this.properties = properties;
    }

    public static Path defaultDirectory() {
        String configured = System.getenv("KODO_DATA");
        return configured == null || configured.isBlank()
                ? Path.of(System.getProperty("user.home"), "kodo-data") : Path.of(configured).toAbsolutePath();
    }

    public static LocalRuntime start(Path directory) {
        try {
            Files.createDirectories(directory);
            if (Files.getFileStore(directory).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
            }
            Path data = directory.resolve("pg");
            boolean existing = Files.exists(data.resolve("PG_VERSION"));
            String encryptionKey = secret(directory.resolve("encryption.key"), existing);
            String password = secret(directory.resolve("database.password"), existing);

            EmbeddedPostgres postgres = EmbeddedPostgres.builder()
                    .setOverrideWorkingDirectory(directory.resolve("pg-bin").toFile())
                    .setDataDirectory(data)
                    .setCleanDataDirectory(false)
                    .setRegisterShutdownHook(false)
                    .setPGStartupWait(Duration.ofSeconds(60))
                    // A Turkish Windows locale name is not ASCII, which initdb rejects.
                    .setLocaleConfig("locale", "C")
                    // initdb reads its own file paths as text in this encoding. A user folder such as "Gökhan"
                    // is not valid UTF-8 on Windows, so only the app's own database is created as UTF-8.
                    .setLocaleConfig("encoding", "SQL_ASCII")
                    // The library is built for tests and turns these off; orders must survive a power cut.
                    .setServerConfig("fsync", "on")
                    .setServerConfig("synchronous_commit", "on")
                    .setServerConfig("max_connections", "40")
                    .setConnectConfig("password", password)
                    .setDataDirectoryCustomizer(LocalRuntime::stopLeftover)
                    .start();
            try {
                prepare(postgres, data, password);
            } catch (IOException | SQLException | RuntimeException failure) {
                postgres.close();
                throw failure;
            }
            return new LocalRuntime(postgres, Map.of(
                    "spring.datasource.url", "jdbc:postgresql://localhost:" + postgres.getPort() + "/" + DATABASE,
                    "spring.datasource.username", "postgres",
                    "spring.datasource.password", password,
                    "app.encryption.key", encryptionKey));
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not start the local database in " + directory, exception);
        } catch (SQLException exception) {
            throw new IllegalStateException("Could not start the local database in " + directory, exception);
        }
    }

    public Map<String, Object> properties() {
        return properties;
    }

    @Override
    public void close() {
        try {
            postgres.close();
        } catch (IOException exception) {
            log.warn("The local database did not stop cleanly; it recovers on the next start.", exception);
        }
    }

    private static String secret(Path file, boolean databaseExists) throws IOException {
        if (Files.exists(file)) return Files.readString(file).trim();
        if (databaseExists) {
            throw new IOException(file + " is missing. Without it the existing data cannot be opened.");
        }
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        String value = Base64.getEncoder().encodeToString(random);
        Files.writeString(file, value);
        return value;
    }

    /** Creates the app's database, and requires the password initdb leaves off for every account on this computer. */
    private static void prepare(EmbeddedPostgres postgres, Path data, String password) throws IOException, SQLException {
        try (var connection = postgres.getPostgresDatabase().getConnection(); var statement = connection.createStatement()) {
            // Base64 has no quote characters, so the literal is safe.
            statement.execute("ALTER ROLE postgres PASSWORD '" + password + "'");
            Files.writeString(data.resolve("pg_hba.conf"), """
                    local all all scram-sha-256
                    host all all 127.0.0.1/32 scram-sha-256
                    host all all ::1/128 scram-sha-256
                    """);
            statement.execute("SELECT pg_reload_conf()");
            try (var found = statement.executeQuery("SELECT 1 FROM pg_database WHERE datname = '" + DATABASE + "'")) {
                if (found.next()) return;
            }
            statement.execute("CREATE DATABASE " + DATABASE + " ENCODING 'UTF8' TEMPLATE template0");
        }
    }

    /**
     * After a hard kill PostgreSQL can outlive the app and hold the folder. The library has already locked
     * the folder here, so no other running copy of the app owns that server.
     */
    private static void stopLeftover(File data) {
        Path pidFile = data.toPath().resolve("postmaster.pid");
        if (!Files.exists(pidFile)) return;
        try {
            // The file also holds the folder name in the system's own encoding; only the first line, digits, matters.
            long pid = Long.parseLong(Files.readAllLines(pidFile, StandardCharsets.ISO_8859_1).getFirst().trim());
            Path server = ProcessHandle.of(pid).flatMap(process -> process.info().command()).map(Path::of).orElse(null);
            // The number may meanwhile belong to another program, even another PostgreSQL; touch only our own copy.
            Path binaries = data.toPath().resolveSibling("pg-bin").toRealPath();
            if (server == null || !server.toRealPath().startsWith(binaries)) return;
            Path control = server.resolveSibling(server.getFileName().toString().replace("postgres", "pg_ctl"));
            new ProcessBuilder(control.toString(), "-D", data.getPath(), "-m", "fast", "-w", "stop")
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
        } catch (IOException | NumberFormatException exception) {
            log.warn("Could not check for a leftover database process.", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
