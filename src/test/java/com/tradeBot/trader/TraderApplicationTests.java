package com.tradeBot.trader;

import com.tradeBot.trader.config.LocalRuntime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.jdbc.core.JdbcTemplate;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Starts the whole app the way main() does, twice, on a folder whose name is not plain ASCII. */
class TraderApplicationTests {

    // Windows can hold the PostgreSQL files for a moment after it stops.
    @TempDir(cleanup = CleanupMode.NEVER)
    static Path temporary;

    @Test
    void dataSurvivesARestartAndOtherSitesAreRejected() throws Exception {
        Path directory = temporary.resolve("Masaüstü kodo");

        start(directory, (context, port) -> {
            context.getBean(JdbcTemplate.class).update("UPDATE users SET alpaca_paper_api_key = 'kept' WHERE username = 'local'");
            assertEquals(200, status(port, "/api/user/api-keys", null));
            assertEquals(403, status(port, "/api/user/api-keys", "https://example.com"));
            assertEquals(200, status(port, "/", null));
            // A browser that kept the pages of an older version must get the new ones.
            HttpRequest again = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/index.html"))
                    .header("If-Modified-Since", "Fri, 01 Jan 2100 00:00:00 GMT").build();
            assertEquals(200, HttpClient.newHttpClient().send(again, HttpResponse.BodyHandlers.discarding()).statusCode());
        });

        leaveServerRunning(directory);

        start(directory, (context, port) -> {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            assertEquals("kept", jdbc.queryForObject("SELECT alpaca_paper_api_key FROM users WHERE username = 'local'", String.class));
            assertEquals("on", jdbc.queryForObject("SHOW fsync", String.class));
            assertEquals("on", jdbc.queryForObject("SHOW synchronous_commit", String.class));
        });
    }

    /** What a killed app leaves behind: PostgreSQL still running on the folder. */
    private static void leaveServerRunning(Path directory) throws Exception {
        Path control;
        try (var files = Files.walk(directory.resolve("pg-bin"))) {
            control = files.filter(file -> file.getFileName().toString().matches("pg_ctl(\\.exe)?")).findFirst().orElseThrow();
        }
        int exit = new ProcessBuilder(control.toString(), "-D", directory.resolve("pg").toString(), "-o", "-p 55987", "-w", "start")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
        assertEquals(0, exit);
    }

    private interface Check {
        void run(org.springframework.context.ConfigurableApplicationContext context, int port) throws Exception;
    }

    private static void start(Path directory, Check check) throws Exception {
        try (LocalRuntime runtime = LocalRuntime.start(directory);
             var context = new SpringApplicationBuilder(TraderApplication.class)
                     .properties(runtime.properties()).run("--server.port=0")) {
            check.run(context, context.getEnvironment().getRequiredProperty("local.server.port", Integer.class));
        }
    }

    private static int status(int port, String path, String origin) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (origin != null) request.header("Origin", origin);
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
