package edu.sfsu.csc413.chess.view.online;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class OnlineServerTest {
    private OnlineServer server;
    private String base;
    private final HttpClient whiteClient = HttpClient.newHttpClient();
    private final HttpClient blackClient = HttpClient.newHttpClient();

    @BeforeEach void start() throws Exception {
        server = new OnlineServer(new InetSocketAddress("127.0.0.1", 0), "https://chess.example");
        server.start();
        base = "http://127.0.0.1:" + server.port();
    }

    @AfterEach void stop() { if (server != null) server.close(); }

    @Test
    void twoIndependentHttpClientsPlayAndObserveOneGame() throws Exception {
        var white = create(false);
        var black = join(white.room());
        assertEquals("WHITE", field(white.body(), "you"));
        assertEquals("BLACK", field(black.body(), "you"));
        assertEquals(200, move(whiteClient, white, 0, "e2e4").statusCode());
        var snapshot = get(blackClient, black);
        assertEquals(200, snapshot.statusCode());
        assertEquals("BLACK", field(snapshot.body(), "turn"));
        assertTrue(snapshot.body().contains("\"history\":[\"e2e4\"]"));
        assertEquals(200, move(blackClient, black, 1, "e7e5").statusCode());
        assertEquals(field(get(whiteClient, white).body(), "board"), field(get(blackClient, black).body(), "board"));
        assertFalse(snapshot.body().contains("\"token\""));
    }

    @Test
    void httpRejectsIllegalMovesWrongTurnsAndOtherRoomsTokens() throws Exception {
        var white = create(false);
        var black = join(white.room());
        var outsider = create(false);
        assertError(409, "WRONG_TURN", move(blackClient, black, 0, "e7e5"));
        assertError(400, "ILLEGAL_MOVE", move(whiteClient, white, 0, "e2e5"));
        assertError(403, "NOT_YOUR_SEAT", send(whiteClient, white.room() + "/moves", outsider.token(), "positionVersion=0&move=e2e4"));
        assertError(401, "AUTH_REQUIRED", send(whiteClient, white.room(), null, null));
        assertTrue(get(whiteClient, white).body().contains("\"history\":[]"));
    }

    @Test
    void completeGameAcrossHttpPublishesMateToBothClients() throws Exception {
        var white = create(false);
        var black = join(white.room());
        assertEquals(200, move(whiteClient, white, 0, "f2f3").statusCode());
        assertEquals(200, move(blackClient, black, 1, "e7e5").statusCode());
        assertEquals(200, move(whiteClient, white, 2, "g2g4").statusCode());
        assertEquals(200, move(blackClient, black, 3, "d8h4").statusCode());
        var a = get(whiteClient, white);
        var b = get(blackClient, black);
        assertEquals("CHECKMATE", field(a.body(), "status"));
        assertEquals(field(a.body(), "board"), field(b.body(), "board"));
        assertEquals("Checkmate. BLACK wins.", field(a.body(), "message"));
    }

    @Test
    void consentAndDuplicateAcceptanceUseTheSameHttpState() throws Exception {
        var white = create(true);
        var black = join(white.room());
        String initial = field(get(whiteClient, white).body(), "board");
        var pending = send(whiteClient, white.room() + "/proposals", white.token(), "positionVersion=0");
        assertEquals(200, pending.statusCode());
        String id = field(pending.body(), "id");
        assertEquals(initial, field(get(blackClient, black).body(), "board"));
        assertError(403, "OPPONENT_ONLY", answer(whiteClient, white, id, "accept"));
        var changed = answer(blackClient, black, id, "accept");
        assertEquals(200, changed.statusCode());
        assertNotEquals(initial, field(changed.body(), "board"));
        var observed = get(whiteClient, white);
        assertEquals(field(changed.body(), "board"), field(observed.body(), "board"));
        assertEquals(field(changed.body(), "announcement"), field(observed.body(), "announcement"));
        assertError(409, "PROPOSAL_EXPIRED", answer(blackClient, black, id, "accept"));
        assertEquals(field(changed.body(), "board"), field(get(blackClient, black).body(), "board"));
    }

    @Test
    void declineAndNormalMovesCancelPendingConsentOverHttp() throws Exception {
        var white = create(true);
        var black = join(white.room());
        String initial = field(white.body(), "board");
        var pending = send(whiteClient, white.room() + "/proposals", white.token(), "positionVersion=0");
        assertEquals(200, answer(blackClient, black, field(pending.body(), "id"), "decline").statusCode());
        assertEquals(initial, field(get(whiteClient, white).body(), "board"));
        var next = send(blackClient, black.room() + "/proposals", black.token(), "positionVersion=0");
        assertEquals(200, move(whiteClient, white, 0, "e2e4").statusCode());
        assertError(409, "PROPOSAL_EXPIRED", answer(whiteClient, white, field(next.body(), "id"), "accept"));
    }

    @Test
    void simultaneousJoinClaimsOnlyOneBlackSeat() throws Exception {
        var white = create(false);
        var request = request(white.room() + "/join", null, "");
        var a = whiteClient.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var b = blackClient.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(List.of(201, 409), List.of(a.get().statusCode(), b.get().statusCode()).stream().sorted().toList());
    }

    @Test
    void simultaneousHttpMovesApplyOnlyOnce() throws Exception {
        var white = create(false);
        join(white.room());
        var a = whiteClient.sendAsync(request(white.room() + "/moves", white.token(), "positionVersion=0&move=e2e4"), HttpResponse.BodyHandlers.ofString());
        var b = blackClient.sendAsync(request(white.room() + "/moves", white.token(), "positionVersion=0&move=d2d4"), HttpResponse.BodyHandlers.ofString());
        assertEquals(List.of(200, 409), List.of(a.get().statusCode(), b.get().statusCode()).stream().sorted().toList());
        assertTrue(get(whiteClient, white).body().contains("\"positionVersion\":1"));
    }

    @Test
    void simultaneousHttpAcceptanceTransformsOnlyOnce() throws Exception {
        var white = create(true);
        var black = join(white.room());
        var pending = send(whiteClient, white.room() + "/proposals", white.token(), "positionVersion=0");
        String body = "id=" + field(pending.body(), "id") + "&decision=accept";
        var a = whiteClient.sendAsync(request(black.room() + "/answer", black.token(), body), HttpResponse.BodyHandlers.ofString());
        var b = blackClient.sendAsync(request(black.room() + "/answer", black.token(), body), HttpResponse.BodyHandlers.ofString());
        assertEquals(List.of(200, 409), List.of(a.get().statusCode(), b.get().statusCode()).stream().sorted().toList());
        assertTrue(get(whiteClient, white).body().contains("\"positionVersion\":1"));
    }

    @Test
    void configuredBrowserOriginWorksAndForeignOriginCannotCreateRooms() throws Exception {
        var allowed = HttpRequest.newBuilder(URI.create(base + "/api/rooms"))
                .header("Origin", "https://chess.example").POST(HttpRequest.BodyPublishers.noBody()).build();
        var response = whiteClient.send(allowed, HttpResponse.BodyHandlers.ofString());
        assertEquals(201, response.statusCode());
        assertEquals("https://chess.example", response.headers().firstValue("Access-Control-Allow-Origin").orElseThrow());
        var denied = HttpRequest.newBuilder(URI.create(base + "/api/rooms"))
                .header("Origin", "https://other.example").POST(HttpRequest.BodyPublishers.noBody()).build();
        var rejected = whiteClient.send(denied, HttpResponse.BodyHandlers.ofString());
        assertError(403, "ORIGIN_DENIED", rejected);
        assertTrue(rejected.headers().firstValue("Access-Control-Allow-Origin").isEmpty());
        var options = HttpRequest.newBuilder(URI.create(base + "/api/rooms"))
                .header("Origin", "https://chess.example").method("OPTIONS", HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(204, whiteClient.send(options, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void rejectsDuplicateUnknownOversizedAndNonFormFields() throws Exception {
        assertError(400, "BAD_REQUEST", send(whiteClient, "", null, "variant=standard&variant=random-change"));
        assertError(400, "BAD_REQUEST", send(whiteClient, "", null, "color=BLACK"));
        assertError(413, "BODY_TOO_LARGE", send(whiteClient, "", null, "x".repeat(1025)));
        var json = HttpRequest.newBuilder(URI.create(base + "/api/rooms")).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
        assertError(415, "CONTENT_TYPE", whiteClient.send(json, HttpResponse.BodyHandlers.ofString()));
    }

    @Test
    void servesOnlyKnownBrowserAssetsAndHealth() throws Exception {
        var home = whiteClient.send(HttpRequest.newBuilder(URI.create(base + "/")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, home.statusCode());
        assertTrue(home.body().contains("Chess Together"));
        assertEquals("no-store", home.headers().firstValue("Cache-Control").orElseThrow());
        for (String asset : List.of("/app.js", "/styles.css", "/config.js", "/health")) {
            assertEquals(200, whiteClient.send(HttpRequest.newBuilder(URI.create(base + asset)).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        }
        assertEquals(404, whiteClient.send(HttpRequest.newBuilder(URI.create(base + "/pom.xml")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertError(405, "METHOD_NOT_ALLOWED", send(whiteClient, "", null, null));
    }

    private Seat create(boolean variant) throws Exception {
        var response = send(whiteClient, "", null, "variant=" + (variant ? "random-change" : "standard"));
        assertEquals(201, response.statusCode(), response.body());
        return new Seat(field(response.body(), "room"), field(response.body(), "token"), response.body());
    }

    private Seat join(String room) throws Exception {
        var response = send(blackClient, room + "/join", null, "");
        assertEquals(201, response.statusCode(), response.body());
        return new Seat(room, field(response.body(), "token"), response.body());
    }

    private HttpResponse<String> move(HttpClient client, Seat seat, int version, String move) throws Exception {
        return send(client, seat.room() + "/moves", seat.token(), "positionVersion=" + version + "&move=" + move);
    }

    private HttpResponse<String> get(HttpClient client, Seat seat) throws Exception {
        return send(client, seat.room(), seat.token(), null);
    }

    private HttpResponse<String> answer(HttpClient client, Seat seat, String id, String decision) throws Exception {
        return send(client, seat.room() + "/answer", seat.token(), "id=" + id + "&decision=" + decision);
    }

    private HttpResponse<String> send(HttpClient client, String suffix, String token, String body) throws Exception {
        return client.send(request(suffix, token, body), HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest request(String suffix, String token, String body) {
        var builder = HttpRequest.newBuilder(URI.create(base + "/api/rooms" + (suffix.isEmpty() ? "" : "/" + suffix))).timeout(Duration.ofSeconds(5));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body == null) builder.GET();
        else builder.header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(body));
        return builder.build();
    }

    private static String field(String json, String name) {
        var match = Pattern.compile("\"" + name + "\":\"([^\"]*)\"").matcher(json);
        assertTrue(match.find(), json);
        return match.group(1);
    }

    private static void assertError(int status, String code, HttpResponse<String> response) {
        assertEquals(status, response.statusCode(), response.body());
        assertEquals(code, field(response.body(), "code"));
    }

    private record Seat(String room, String token, String body) {}
}