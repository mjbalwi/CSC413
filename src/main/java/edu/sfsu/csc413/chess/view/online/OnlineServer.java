package edu.sfsu.csc413.chess.view.online;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/** JDK-only HTTP transport and static browser assets. All room logic is in RoomService. */
public final class OnlineServer implements AutoCloseable {
    private static final Pattern ROOM_PATH = Pattern.compile("/api/rooms/([A-Z2-9]{8})(?:/(join|moves|proposals|answer))?");
    private static final Map<String, String> ASSETS = Map.of(
            "/", "index.html", "/index.html", "index.html", "/styles.css", "styles.css",
            "/app.js", "app.js", "/config.js", "config.js");
    private final HttpServer server;
    private final ExecutorService executor;
    private final RoomService rooms;
    private final String allowedOrigin;

    public OnlineServer(InetSocketAddress address, String allowedOrigin) throws IOException {
        this(address, allowedOrigin, new RoomService());
    }

    OnlineServer(InetSocketAddress address, String allowedOrigin, RoomService rooms) throws IOException {
        this.allowedOrigin = normalizeOrigin(allowedOrigin);
        this.rooms = rooms;
        server = HttpServer.create(address, 64);
        executor = Executors.newFixedThreadPool(16);
        server.setExecutor(executor);
        server.createContext("/", this::handle);
    }

    public void start() { server.start(); }
    public int port() { return server.getAddress().getPort(); }

    public static void launch(String portArgument) {
        String configuredPort = portArgument == null ? System.getenv().getOrDefault("PORT", "8080") : portArgument;
        int port = Integer.parseInt(configuredPort);
        String bind = System.getenv().getOrDefault("CHESS_BIND", "127.0.0.1");
        try {
            OnlineServer online = new OnlineServer(new InetSocketAddress(bind, port), System.getenv("CHESS_ORIGIN"));
            Runtime.getRuntime().addShutdownHook(new Thread(online::close));
            online.start();
            System.out.println("Online chess listening on " + bind + ":" + online.port());
            System.out.println("Local browser: http://localhost:" + online.port());
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not start online chess.", failure);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try {
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            exchange.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            checkOrigin(exchange);
            if (exchange.getRequestMethod().equals("OPTIONS")) {
                exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
                exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization, Content-Type");
                exchange.sendResponseHeaders(204, -1);
            } else {
                route(exchange);
            }
        } catch (RoomService.Failure failure) {
            json(exchange, failure.status(), OnlineJson.error(failure.code(), failure.getMessage()));
        } catch (IllegalArgumentException failure) {
            json(exchange, 400, OnlineJson.error("BAD_REQUEST", "Malformed request."));
        } catch (RuntimeException failure) {
            System.err.println("Online request failed: " + failure.getClass().getSimpleName());
            json(exchange, 500, OnlineJson.error("SERVER_ERROR", "The request could not be completed."));
        } finally {
            exchange.close();
        }
    }

    private void route(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.equals("/health")) {
            requireMethod(exchange, "GET");
            json(exchange, 200, "{\"ok\":true}");
        } else if (path.equals("/api/rooms")) {
            requireMethod(exchange, "POST");
            Map<String, String> form = form(exchange, Set.of("variant"));
            String variant = form.getOrDefault("variant", "standard");
            if (!variant.equals("standard") && !variant.equals("random-change")) throw badRequest();
            json(exchange, 201, OnlineJson.admission(rooms.create(variant.equals("random-change"))));
        } else if (path.startsWith("/api/")) {
            roomRequest(exchange, path);
        } else {
            serveAsset(exchange, path);
        }
    }

    private void roomRequest(HttpExchange exchange, String path) throws IOException {
        var match = ROOM_PATH.matcher(path);
        if (!match.matches()) throw new RoomService.Failure(404, "NOT_FOUND", "Endpoint not found.");
        String room = match.group(1);
        String action = match.group(2);
        if (action == null) {
            requireMethod(exchange, "GET");
            json(exchange, 200, OnlineJson.state(rooms.state(room, token(exchange))));
            return;
        }
        requireMethod(exchange, "POST");
        switch (action) {
            case "join" -> {
                form(exchange, Set.of());
                json(exchange, 201, OnlineJson.admission(rooms.join(room)));
            }
            case "moves" -> {
                var fields = form(exchange, Set.of("positionVersion", "move"));
                var state = rooms.move(room, token(exchange), positionVersion(fields), fields.get("move"));
                json(exchange, 200, OnlineJson.state(state));
            }
            case "proposals" -> {
                var fields = form(exchange, Set.of("positionVersion"));
                json(exchange, 200, OnlineJson.state(rooms.propose(room, token(exchange), positionVersion(fields))));
            }
            case "answer" -> {
                var fields = form(exchange, Set.of("id", "decision"));
                String decision = fields.getOrDefault("decision", "");
                if (!decision.equals("accept") && !decision.equals("decline")) throw badRequest();
                var state = rooms.answer(room, token(exchange), fields.get("id"), decision.equals("accept"));
                json(exchange, 200, OnlineJson.state(state));
            }
            default -> throw badRequest();
        }
    }

    private void serveAsset(HttpExchange exchange, String path) throws IOException {
        requireMethod(exchange, "GET");
        String file = ASSETS.get(path);
        if (file == null) throw new RoomService.Failure(404, "NOT_FOUND", "Page not found.");
        try (var input = OnlineServer.class.getResourceAsStream("/online/" + file)) {
            if (input == null) throw new RoomService.Failure(404, "NOT_FOUND", "Browser assets are unavailable.");
            String type = file.endsWith(".js") ? "text/javascript" : file.endsWith(".css") ? "text/css" : "text/html";
            send(exchange, 200, type + "; charset=utf-8", input.readAllBytes());
        }
    }

    private void checkOrigin(HttpExchange exchange) {
        String origin = exchange.getRequestHeaders().getFirst("Origin");
        if (origin == null) return; // Non-browser clients must still authenticate their seat.
        String host = exchange.getRequestHeaders().getFirst("Host");
        if (!origin.equals(allowedOrigin) && !origin.equals("http://" + host) && !origin.equals("https://" + host)) {
            throw new RoomService.Failure(403, "ORIGIN_DENIED", "This browser origin is not allowed.");
        }
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
        exchange.getResponseHeaders().set("Vary", "Origin");
    }

    private static String normalizeOrigin(String origin) {
        if (origin == null || origin.isBlank()) return "";
        String result = origin.trim().replaceAll("/+$", "");
        URI uri = URI.create(result);
        if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getUserInfo() != null || !uri.getPath().isEmpty() || uri.getQuery() != null || uri.getFragment() != null) {
            throw new IllegalArgumentException("CHESS_ORIGIN must be one http(s) origin, without a path.");
        }
        return result;
    }

    private static String token(HttpExchange exchange) {
        var values = exchange.getRequestHeaders().get("Authorization");
        if (values == null || values.size() != 1 || !values.getFirst().startsWith("Bearer ")) return null;
        return values.getFirst().substring(7);
    }

    private static Map<String, String> form(HttpExchange exchange, Set<String> allowed) throws IOException {
        byte[] bytes = exchange.getRequestBody().readNBytes(1025);
        if (bytes.length > 1024) throw new RoomService.Failure(413, "BODY_TOO_LARGE", "Request body exceeds 1024 bytes.");
        Map<String, String> fields = new HashMap<>();
        if (bytes.length == 0) return fields;
        String type = exchange.getRequestHeaders().getFirst("Content-Type");
        if (type == null || !type.split(";", 2)[0].trim().equalsIgnoreCase("application/x-www-form-urlencoded")) {
            throw new RoomService.Failure(415, "CONTENT_TYPE", "Use application/x-www-form-urlencoded.");
        }
        for (String field : new String(bytes, StandardCharsets.UTF_8).split("&", -1)) {
            String[] parts = field.split("=", 2);
            String key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
            String value = parts.length == 2 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
            if (!allowed.contains(key) || fields.putIfAbsent(key, value) != null) throw badRequest();
        }
        return fields;
    }

    private static long positionVersion(Map<String, String> fields) {
        long value = Long.parseLong(fields.getOrDefault("positionVersion", ""));
        if (value < 0) throw badRequest();
        return value;
    }

    private static RoomService.Failure badRequest() {
        return new RoomService.Failure(400, "BAD_REQUEST", "Missing, duplicate, or unsupported request fields.");
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        if (!exchange.getRequestMethod().equals(method)) {
            exchange.getResponseHeaders().set("Allow", method);
            throw new RoomService.Failure(405, "METHOD_NOT_ALLOWED", "Use " + method + ".");
        }
    }

    private static void json(HttpExchange exchange, int status, String body) throws IOException {
        send(exchange, status, "application/json; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type);
        exchange.sendResponseHeaders(status, body.length);
        exchange.getResponseBody().write(body);
    }

    @Override public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
