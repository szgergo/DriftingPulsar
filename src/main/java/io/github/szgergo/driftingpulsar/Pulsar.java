package io.github.szgergo.driftingpulsar;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.Strictness;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

/** Mission commands for the active local session. */
public final class Pulsar {
    public record State(Map<Integer, Integer> offsetMs, int fidelity) {
        public State {
            offsetMs = Map.copyOf(offsetMs);
        }

        public int offsetMs(int carrier) {
            if (!offsetMs.containsKey(carrier)) throw new IllegalArgumentException("Use carrier 1, 2 or 3.");
            return offsetMs.get(carrier);
        }
    }

    static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    static final String BASE = "http://127.0.0.1:4173";
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1).build();

    private Pulsar() {}

    public static State status() throws IOException, InterruptedException {
        return request(null);
    }

    public static State adjust(int carrier, int deltaMs) throws IOException, InterruptedException {
        return request(Map.of("action", "adjust", "carrier", carrier, "deltaMs", deltaMs));
    }

    public static State sync(int carrier) throws IOException, InterruptedException {
        return request(Map.of("action", "sync", "carrier", carrier));
    }

    public static State sync() throws IOException, InterruptedException {
        return request(Map.of("action", "sync"));
    }

    public static State scan(int value) throws IOException, InterruptedException {
        return request(Map.of("action", "scan", "value", value));
    }

    public static State reset() throws IOException, InterruptedException {
        return request(Map.of("action", "reset"));
    }

    private static State request(Map<String, ?> command) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(BASE + (command == null ? "/api/state" : "/api/command")));
        if (command != null) {
            request.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(command)));
        }
        HttpResponse<String> response;
        try {
            response = CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IOException("Start driftingpulsar connect first and leave it running.", e);
        }
        if (response.statusCode() != 200) {
            throw new IllegalArgumentException(JSON.fromJson(response.body(), JsonObject.class).get("error").getAsString());
        }
        return JSON.fromJson(response.body(), State.class);
    }
}
