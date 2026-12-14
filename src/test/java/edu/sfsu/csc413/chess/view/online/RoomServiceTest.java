package edu.sfsu.csc413.chess.view.online;

import edu.sfsu.csc413.chess.engine.Game;
import edu.sfsu.csc413.chess.engine.GameStatus;
import edu.sfsu.csc413.chess.factory.BoardFactory;
import edu.sfsu.csc413.chess.model.Color;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class RoomServiceTest {
    private final RoomService rooms = new RoomService();

    @Test
    void twoClientsShareOneGameAndReceiveOppositeSeats() {
        var white = rooms.create();
        var black = rooms.join(white.state().room());
        assertEquals(Color.WHITE, white.state().you());
        assertEquals(Color.BLACK, black.state().you());
        assertNotEquals(white.token(), black.token());
        assertEquals(white.state().board(), black.state().board());
        var moved = rooms.move(white.state().room(), white.token(), 0, "e2e4");
        var observed = rooms.state(white.state().room(), black.token());
        assertEquals(moved.board(), observed.board());
        assertEquals(List.of("e2e4"), observed.history());
        assertEquals(Color.BLACK, observed.turn());
        assertEquals(1, observed.positionVersion());
        assertFalse(observed.legalMoves().isEmpty());
        assertTrue(rooms.state(white.state().room(), white.token()).legalMoves().isEmpty());
    }

    @Test
    void illegalMoveLeavesTheEntirePositionUnchanged() {
        var white = rooms.create();
        rooms.join(white.state().room());
        var before = rooms.state(white.state().room(), white.token());
        assertFailure("ILLEGAL_MOVE", () -> rooms.move(before.room(), white.token(), 0, "e2e5"));
        assertEquals(before, rooms.state(before.room(), white.token()));
        assertFailure("ILLEGAL_MOVE", () -> rooms.move(before.room(), white.token(), 0, "e7e5"));
        assertEquals(before, rooms.state(before.room(), white.token()));
    }

    @Test
    void blackCannotMoveFirstAndWhiteCannotMoveTwice() {
        var white = rooms.create();
        var black = rooms.join(white.state().room());
        assertFailure("WRONG_TURN", () -> rooms.move(white.state().room(), black.token(), 0, "e7e5"));
        rooms.move(white.state().room(), white.token(), 0, "e2e4");
        assertFailure("WRONG_TURN", () -> rooms.move(white.state().room(), white.token(), 1, "d2d4"));
        assertEquals(1, rooms.state(white.state().room(), black.token()).history().size());
    }

    @Test
    void requestsMustOwnASeatInThatSpecificRoom() {
        var white = rooms.create();
        rooms.join(white.state().room());
        var outsider = rooms.create();
        assertFailure("AUTH_REQUIRED", () -> rooms.state(white.state().room(), null));
        assertFailure("NOT_YOUR_SEAT", () -> rooms.state(white.state().room(), outsider.token()));
        assertFailure("NOT_YOUR_SEAT", () -> rooms.move(white.state().room(), outsider.token(), 0, "e2e4"));
        assertTrue(rooms.state(white.state().room(), white.token()).history().isEmpty());
    }

    @Test
    void cannotPlayBeforeTheSecondPlayerJoins() {
        var white = rooms.create();
        assertFalse(white.state().ready());
        assertFailure("WAITING", () -> rooms.move(white.state().room(), white.token(), 0, "e2e4"));
    }

    @Test
    void staleRequestsCannotApplyToANewerPosition() {
        var white = rooms.create();
        var black = rooms.join(white.state().room());
        rooms.move(white.state().room(), white.token(), 0, "e2e4");
        assertFailure("STALE_POSITION", () -> rooms.move(white.state().room(), black.token(), 0, "e7e5"));
        assertEquals(1, rooms.state(white.state().room(), black.token()).history().size());
    }

    @Test
    void onlyTwoPlayersCanJoinAndRoomsAreBounded() {
        var white = rooms.create();
        rooms.join(white.state().room());
        assertFailure("ROOM_FULL", () -> rooms.join(white.state().room()));
        RoomService limited = new RoomService(Game::new, 1);
        limited.create();
        assertFailure("ROOM_LIMIT", limited::create);
    }

    @Test
    void simultaneousMovesFromOneSeatApplyOnlyOnce() throws Exception {
        var white = rooms.create();
        rooms.join(white.state().room());
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = CompletableFuture.supplyAsync(() -> raceMove(go, white, "e2e4"), pool);
            var b = CompletableFuture.supplyAsync(() -> raceMove(go, white, "d2d4"), pool);
            go.countDown();
            assertEquals(List.of(200, 409), List.of(a.get(), b.get()).stream().sorted().toList());
        }
        var state = rooms.state(white.state().room(), white.token());
        assertEquals(1, state.history().size());
        assertEquals(Color.BLACK, state.turn());
    }

    @Test
    void simultaneousMovesFromBothSeatsApplyOnlyTheSideToMove() throws Exception {
        var white = rooms.create();
        var black = rooms.join(white.state().room());
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = CompletableFuture.supplyAsync(() -> raceMove(go, white, "e2e4"), pool);
            var b = CompletableFuture.supplyAsync(() -> raceMove(go, black, "e7e5"), pool);
            go.countDown();
            assertEquals(200, a.get());
            assertEquals(409, b.get());
        }
        var state = rooms.state(white.state().room(), black.token());
        assertEquals(List.of("e2e4"), state.history());
        assertEquals(Color.BLACK, state.turn());
        assertEquals(1, state.positionVersion());
    }

    @Test
    void completeGamePublishesTheSameMateToBothPlayers() {
        var white = rooms.create();
        var black = rooms.join(white.state().room());
        rooms.move(white.state().room(), white.token(), 0, "f2f3");
        rooms.move(white.state().room(), black.token(), 1, "e7e5");
        rooms.move(white.state().room(), white.token(), 2, "g2g4");
        var finalMove = rooms.move(white.state().room(), black.token(), 3, "d8h4");
        var observed = rooms.state(white.state().room(), white.token());
        assertEquals(GameStatus.CHECKMATE, observed.status());
        assertEquals(finalMove.board(), observed.board());
        assertEquals("Checkmate. BLACK wins.", observed.message());
        assertEquals(finalMove.message(), observed.message());
        assertTrue(observed.legalMoves().isEmpty());
        assertFailure("GAME_OVER", () -> rooms.move(white.state().room(), white.token(), 4, "e2e4"));
    }

    @Test
    void promotionUsesTheExistingController() {
        RoomService promotion = new RoomService(
                () -> new Game(BoardFactory.fromFen("k7/4P3/8/8/8/8/8/4K3"), Color.WHITE), 1);
        var white = promotion.create();
        promotion.join(white.state().room());
        var state = promotion.move(white.state().room(), white.token(), 0, "e7e8n");
        assertEquals('N', state.board().charAt(60));
        assertEquals(List.of("e7e8n"), state.history());
    }

    private int raceMove(CountDownLatch go, RoomService.Admission player, String move) {
        try {
            go.await();
            rooms.move(player.state().room(), player.token(), 0, move);
            return 200;
        } catch (RoomService.Failure failure) {
            return failure.status();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(failure);
        }
    }

    private static void assertFailure(String code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(RoomService.Failure.class, action).code());
    }
}
