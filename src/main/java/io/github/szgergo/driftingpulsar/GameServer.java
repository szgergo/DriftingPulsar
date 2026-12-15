package io.github.szgergo.driftingpulsar;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;

final class GameServer implements AutoCloseable {
    static final String MOTHERSHIP = "http://driftingpulsar.localhost:4173/mothership";
    static final String FALLBACK = "http://localhost:4173/mothership";
    private static final Set<String> HOSTS = Set.of("127.0.0.1:4173", "localhost:4173", "driftingpulsar.localhost:4173");
    private static final Set<String> PAGES = Set.of("/", "/index.html", "/mothership", "/mothership/");
    private static final Pulsar.State INITIAL = new Pulsar.State(Map.of(1, 0, 2, 120, 3, -85), 35);

    private final HttpServer server;
    private final byte[] page;
    private final Set<ArrayBlockingQueue<String>> clients = new HashSet<>();
    private volatile Pulsar.State state = INITIAL;

    GameServer() throws IOException {
        try (var html = GameServer.class.getResourceAsStream("/index.html")) {
            if (html == null) throw new IOException("Missing Mothership page. Rebuild the game image.");
            page = new String(html.readAllBytes(), UTF_8)
                    .replace("<head>", "<head><meta name=\"pulsar-link\" content=\"local\">").getBytes(UTF_8);
        }
        // Docker publishes this container port only on the host's IPv4 loopback.
        server = HttpServer.create(new InetSocketAddress(System.getProperty("pulsar.bind", "127.0.0.1"), 4173), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", this::handle);
        server.start();
    }

    @Override public void close() {
        server.stop(0);
    }

    private static int integer(JsonObject command, String key, String message) {
        var field = command.get(key);
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException(message);
        try {
            return field.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException(message, e);
        }
    }

    private record Event(Pulsar.State state, String action, Integer carrier) {
        String data() {
            return "data: " + Pulsar.JSON.toJson(this) + "\n\n";
        }
    }

    private synchronized Pulsar.State apply(JsonObject command) {
        var field = command.get("action");
        var action = field != null && field.isJsonPrimitive() ? field.getAsString() : "";
        Integer carrier = null;
        switch (action) {
            case "sync", "adjust" -> {
                int two = state.offsetMs(2), three = state.offsetMs(3);
                if (action.equals("sync") && !command.has("carrier")) {
                    two = three = 0;
                } else {
                    String message = action.equals("adjust") ? "Use carrier 2 or 3 and an integer deltaMs."
                            : "Use carrier 2 or 3. Carrier 1 is the reference.";
                    carrier = integer(command, "carrier", message);
                    if (carrier != 2 && carrier != 3) throw new IllegalArgumentException(message);
                    long next = action.equals("sync") ? 0
                            : (long) state.offsetMs(carrier) + integer(command, "deltaMs", message);
                    if (Math.abs(next) > 60000) throw new IllegalArgumentException("Offset exceeds 60000 ms.");
                    if (carrier == 2) two = (int) next;
                    else three = (int) next;
                }
                state = new Pulsar.State(Map.of(1, 0, 2, two, 3, three), state.fidelity());
            }
            case "scan" -> {
                String message = "Fidelity must be 5 to 100 in steps of 5.";
                int value = integer(command, "value", message);
                if (value < 5 || value > 100 || value % 5 != 0) throw new IllegalArgumentException(message);
                state = new Pulsar.State(state.offsetMs(), value);
            }
            case "reset" -> state = INITIAL;
            default -> throw new IllegalArgumentException("Unknown action. Use adjust, sync, scan or reset.");
        }
        String event = new Event(state, action, carrier).data();
        for (var client : clients) {
            // Never let a slow tab block commands. Reconnect it with a fresh snapshot.
            if (!client.offer(event)) {
                client.clear();
                client.add("");
            }
        }
        return state;
    }

    private void stream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.sendResponseHeaders(200, 0);
        var client = new ArrayBlockingQueue<String>(128);
        synchronized (this) {
            client.add(new Event(state, "snapshot", null).data());
            clients.add(client);
        }
        try (var output = exchange.getResponseBody()) {
            while (true) {
                String event = client.poll(15, TimeUnit.SECONDS);
                if ("".equals(event)) return;
                output.write((event == null ? ": pulse\n\n" : event).getBytes(UTF_8));
                output.flush();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (this) {
                clients.remove(client);
            }
        }
    }

    private static void json(HttpExchange exchange, int code, Object value) throws IOException {
        byte[] bytes = Pulsar.JSON.toJson(value).getBytes(UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(code, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private void command(HttpExchange exchange) throws IOException {
        String type = exchange.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.split(";", 2)[0].equalsIgnoreCase("application/json")) {
            json(exchange, 415, Map.of("error", "Send application/json."));
            return;
        }
        byte[] body = exchange.getRequestBody().readNBytes(2049);
        if (body.length > 2048) {
            json(exchange, 413, Map.of("error", "Request too large."));
            return;
        }
        try {
            var command = Pulsar.JSON.fromJson(new String(body, UTF_8), JsonObject.class);
            if (command == null) throw new IllegalArgumentException("Expected a JSON command.");
            json(exchange, 200, apply(command));
        } catch (JsonParseException e) {
            json(exchange, 400, Map.of("error", "Invalid JSON command."));
        } catch (IllegalArgumentException e) {
            json(exchange, 400, Map.of("error", e.getMessage()));
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            var request = exchange.getRequestHeaders();
            String host = request.getFirst("Host");
            if (host == null || !HOSTS.contains(host) || request.get("Host").size() != 1 ||
                    (request.containsKey("Origin") && !request.get("Origin").equals(java.util.List.of("http://" + host)))) {
                json(exchange, 403, Map.of("error", "Use " + MOTHERSHIP));
                return;
            }
            headers.set("Cross-Origin-Resource-Policy", "same-origin");
            headers.set("Content-Security-Policy", "frame-ancestors 'none'; connect-src 'self'; base-uri 'none'");
            headers.set("Referrer-Policy", "no-referrer");
            String method = exchange.getRequestMethod();
            var uri = exchange.getRequestURI();
            if (method.equals("GET") && PAGES.contains(uri.getRawPath())) {
                headers.set("Content-Type", "text/html; charset=utf-8");
                exchange.sendResponseHeaders(200, page.length);
                exchange.getResponseBody().write(page);
            } else if (method.equals("GET") && uri.toString().equals("/api/state")) {
                json(exchange, 200, state);
            } else if (method.equals("GET") && uri.toString().equals("/api/events")) {
                stream(exchange);
            } else if (method.equals("POST") && uri.toString().equals("/api/command")) {
                command(exchange);
            } else {
                json(exchange, 404, Map.of("error", "Unknown route."));
            }
        }
    }
}
