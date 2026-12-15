package io.github.szgergo.driftingpulsar;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class SessionTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Pulsar.State INITIAL = new Pulsar.State(Map.of(1, 0, 2, 120, 3, -85), 35);
    private Path folder;
    private Path log;

    private Process start(String... args) throws IOException {
        var command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                DriftingPulsar.class.getName()));
        command.addAll(List.of(args));
        return new ProcessBuilder(command).directory(folder.toFile())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile())).start();
    }

    private void run(String... args) throws Exception {
        var child = start(args);
        if (!child.waitFor(15, TimeUnit.SECONDS)) {
            child.destroyForcibly();
            throw new AssertionError("CLI timed out: " + Files.readString(log));
        }
        assertEquals(0, child.exitValue(), Files.readString(log));
    }

    private void await(String text) throws Exception {
        for (int i = 0; i < 150; i++) {
            if (Files.readString(log).contains(text)) return;
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for " + text + ": " + Files.readString(log));
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(Pulsar.BASE + path));
    }

    private static int post(String body, String origin, String type) throws Exception {
        var request = request("/api/command").header("Origin", origin).header("Content-Type", type)
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return HTTP.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private void exercise() throws Exception {
        await("Watching ");
        assertTrue(Files.readString(log).contains(GameServer.MOTHERSHIP));
        var page = HTTP.send(request("/mothership").build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("name=\"pulsar-link\""));
        assertEquals(404, HTTP.send(request("/Carrier.java").build(), HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(403, post("{\"action\":\"sync\"}", "https://example.org", "application/json"));
        assertEquals(415, post("{}", Pulsar.BASE, "text/plain"));
        assertEquals(413, post(" ".repeat(2049), Pulsar.BASE, "application/json"));
        for (String invalid : List.of("{", "null", "[]", "{\"action\":\"sync\",\"carrier\":null}",
                "{\"action\":\"adjust\",\"carrier\":1,\"deltaMs\":5}",
                "{\"action\":\"adjust\",\"carrier\":2,\"deltaMs\":59881}",
                "{\"action\":\"adjust\",\"carrier\":3,\"deltaMs\":0.5}",
                "{\"action\":\"scan\",\"value\":\"80\"}", "{\"action\":\"scan\",\"value\":102}")) {
            assertEquals(400, post(invalid, Pulsar.BASE, "application/json"), invalid);
        }
        assertEquals(INITIAL, Pulsar.status());
        var events = HTTP.send(request("/api/events").build(), HttpResponse.BodyHandlers.ofInputStream());
        Path mission = folder.resolve("Carrier.java");
        String initial = Files.readString(mission);
        try (var stream = new BufferedReader(new InputStreamReader(events.body()))) {
            assertTrue(stream.readLine().contains("\"action\":\"snapshot\""));
            assertEquals("", stream.readLine());
            Files.writeString(mission, initial + "\n// saved edit\n");
            await("Carrier 2 offset: 0 ms");
            assertTrue(stream.readLine().contains("\"action\":\"adjust\""));
            assertEquals(0, Pulsar.status().offsetMs(2));
        }
        run("init");
        assertTrue(Files.readString(mission).contains("saved edit"));
        run("sync", "3");
        run("scan", "80");
        assertEquals(new Pulsar.State(Map.of(1, 0, 2, 0, 3, 0), 80), Pulsar.status());
        run("reset");
        assertEquals(INITIAL, Pulsar.status());
        run("run");
        assertEquals(new Pulsar.State(Map.of(1, 0, 2, 0, 3, -85), 35), Pulsar.status());
        Files.writeString(folder.resolve("Other.java"), """
                package missions;
                import io.github.szgergo.driftingpulsar.Pulsar;
                class Other {
                    void main() throws Exception { Pulsar.adjust(3, 42); }
                }
                """);
        run("run", "Other.java");
        assertEquals(-43, Pulsar.status().offsetMs(3));
        assertEquals(0, Pulsar.sync().offsetMs(3));
    }

    @Test
    @Timeout(90)
    void mothershipApiCliAndMissionWatcher(@TempDir Path temp) throws Exception {
        folder = Files.createDirectory(temp.resolve("missions"));
        log = folder.resolve("session.log");
        Process session = start("connect", "--no-open", "--watch");
        try {
            exercise();
        } finally {
            session.destroy();
            if (!session.waitFor(5, TimeUnit.SECONDS)) session.destroyForcibly();
        }
    }
}
