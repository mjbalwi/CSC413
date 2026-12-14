package edu.sfsu.csc413.chess.view.online;

import edu.sfsu.csc413.chess.engine.Game;
import edu.sfsu.csc413.chess.engine.GameStatus;
import edu.sfsu.csc413.chess.factory.BoardFactory;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Position;
import edu.sfsu.csc413.chess.view.BoardView;
import edu.sfsu.csc413.chess.view.GameController;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class RandomChangeTest {
    private final RoomService rooms = new RoomService();

    @Test
    void proposingIsConsentButCannotChangeTheBoardWithoutTheOpponent() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        assertNotNull(pending.proposal());
        assertEquals(Color.WHITE, pending.proposal().proposedBy());
        assertEquals(white.state().board(), pending.board());
        assertEquals(0, pending.positionVersion());
        assertEquals(pending.proposal(), rooms.state(pending.room(), black.token()).proposal());
        failure("OPPONENT_ONLY", () -> rooms.answer(pending.room(), white.token(), pending.proposal().id(), true));
        assertEquals(pending.board(), rooms.state(pending.room(), white.token()).board());
        failure("PROPOSAL_PENDING", () -> rooms.propose(pending.room(), black.token(), 0));
    }

    @Test
    void declineLeavesBoardTurnAndPositionRevisionUnchanged() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        var declined = rooms.answer(pending.room(), black.token(), pending.proposal().id(), false);
        assertEquals(pending.board(), declined.board());
        assertEquals(pending.turn(), declined.turn());
        assertEquals(pending.positionVersion(), declined.positionVersion());
        assertNull(declined.proposal());
        assertTrue(declined.announcement().contains("declined"));
    }

    @Test
    void ordinaryMoveCancelsConsentAndIllegalAttemptDoesNot() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), black.token(), 0);
        failure("ILLEGAL_MOVE", () -> rooms.move(pending.room(), white.token(), 0, "e2e5"));
        assertNotNull(rooms.state(pending.room(), black.token()).proposal());
        var moved = rooms.move(pending.room(), white.token(), 0, "e2e4");
        assertNull(moved.proposal());
        failure("PROPOSAL_EXPIRED", () -> rooms.answer(pending.room(), white.token(), pending.proposal().id(), true));
        assertEquals(List.of("e2e4"), rooms.state(pending.room(), black.token()).history());
    }

    @Test
    void acceptanceChangesExactlyOnePieceAndBothClientsSeeTheSameResult() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        var accepted = rooms.answer(pending.room(), black.token(), pending.proposal().id(), true);
        assertOneValidChange(pending.board(), accepted.board());
        assertEquals(pending.turn(), accepted.turn());
        assertEquals(1, accepted.positionVersion());
        assertNull(accepted.proposal());
        assertFalse(accepted.announcement().isBlank());
        var observed = rooms.state(pending.room(), white.token());
        assertEquals(accepted.board(), observed.board());
        assertEquals(accepted.announcement(), observed.announcement());
        assertEquals(accepted.positionVersion(), observed.positionVersion());
        failure("PROPOSAL_EXPIRED", () -> rooms.answer(pending.room(), black.token(), pending.proposal().id(), true));
        assertEquals(accepted.board(), rooms.state(pending.room(), black.token()).board());
    }

    @Test
    void onlyTheOwningOpponentCanAnswerTheMatchingProposal() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var stranger = rooms.create(true);
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        failure("NOT_YOUR_SEAT", () -> rooms.answer(pending.room(), stranger.token(), pending.proposal().id(), true));
        failure("PROPOSAL_EXPIRED", () -> rooms.answer(pending.room(), black.token(), "old-proposal", true));
        assertNotNull(rooms.state(pending.room(), white.token()).proposal());
    }

    @Test
    void standardRoomsRejectVariantActions() {
        var white = rooms.create();
        rooms.join(white.state().room());
        failure("VARIANT_DISABLED", () -> rooms.propose(white.state().room(), white.token(), 0));
    }

    @Test
    void simultaneousAcceptsTransformOnlyOnce() throws Exception {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = CompletableFuture.supplyAsync(() -> accept(go, black, pending), pool);
            var b = CompletableFuture.supplyAsync(() -> accept(go, black, pending), pool);
            go.countDown();
            assertEquals(List.of(200, 409), List.of(a.get(), b.get()).stream().sorted().toList());
        }
        var finalState = rooms.state(pending.room(), white.token());
        assertEquals(1, finalState.positionVersion());
        assertOneValidChange(pending.board(), finalState.board());
    }

    @Test
    void normalMoveHistorySurvivesASeparateVariantPosition() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        rooms.move(white.state().room(), white.token(), 0, "e2e4");
        var pending = rooms.propose(white.state().room(), white.token(), 1);
        var changed = rooms.answer(pending.room(), black.token(), pending.proposal().id(), true);
        var moved = rooms.move(pending.room(), black.token(), 2, changed.legalMoves().getFirst());
        assertEquals(2, moved.history().size());
        assertEquals("e2e4", moved.history().getFirst());
        assertEquals(3, moved.positionVersion());
    }

    @Test
    void aChangedCornerRookLosesOnlyItsOwnCastlingRight() {
        var controller = new RandomChangeController(
                new Game(BoardFactory.fromFen("r3k2r/8/8/8/8/8/8/R3K2R"), Color.WHITE), new SilentView());
        assertEquals(15, controller.game().castlingRights());
        assertTrue(controller.transform(firstChoice()).orElseThrow().contains("rook on a1"));
        assertEquals(1 | 4 | 8, controller.game().castlingRights());
        List<String> moves = controller.game().legalMoves().stream().map(Object::toString).toList();
        assertTrue(moves.contains("e1g1"));
        assertFalse(moves.contains("e1c1"));
    }

    @Test
    void castlingRightsAlreadyLostStayLostAfterAChange() {
        Game moved = new Game(BoardFactory.fromFen("r3k2r/8/8/8/8/8/8/R3K2R"), Color.WHITE, 0, null);
        var controller = new RandomChangeController(moved, new SilentView());
        assertTrue(controller.transform(firstChoice()).isPresent());
        assertEquals(0, controller.game().castlingRights());
        List<String> moves = controller.game().legalMoves().stream().map(Object::toString).toList();
        assertFalse(moves.contains("e1g1"));
    }

    @Test
    void aChangedDoublePushedPawnCanNoLongerBeTakenEnPassant() {
        Game game = new Game(BoardFactory.fromFen("4k3/8/8/3pP3/8/8/8/4K3"), Color.WHITE, 0, Position.parse("d6"));
        assertTrue(game.legalMoves().stream().anyMatch(move -> move.toString().equals("e5d6")));
        var controller = new RandomChangeController(game, new SilentView());
        assertTrue(controller.transform(firstChoice()).orElseThrow().contains("pawn on d5"));
        assertTrue(controller.game().enPassantSquare().isEmpty());
        assertFalse(controller.game().legalMoves().stream().anyMatch(move -> move.toString().equals("e5d6")));
    }

    @Test
    void enPassantSurvivesAChangeElsewhere() {
        Game game = new Game(BoardFactory.fromFen("4k3/8/8/3pP3/8/8/8/4K3"), Color.WHITE, 0, Position.parse("d6"));
        var controller = new RandomChangeController(game, new SilentView());
        assertTrue(controller.transform(lastChoice()).orElseThrow().contains("pawn on e5"));
        assertEquals(Position.parse("d6"), controller.game().enPassantSquare().orElseThrow());
    }

    @Test
    void unsafeReplacementsAreFilteredUsingTheEngineForBothKings() {
        Game initial = new Game(BoardFactory.fromFen("k3r3/8/8/8/8/8/8/4K3"), Color.WHITE);
        var controller = new RandomChangeController(initial, new SilentView());
        assertTrue(controller.transform(lastChoice()).isPresent());
        assertFalse(isCheck(new Game(controller.game().board(), Color.WHITE).status()));
        assertFalse(isCheck(new Game(controller.game().board(), Color.BLACK).status()));
        assertEquals(Color.WHITE, controller.game().sideToMove());
        assertEquals('r', initial.board().pieceAt(new edu.sfsu.csc413.chess.model.Position(4, 7)).symbol());
    }

    @Test
    void stalemateIsAnAllowedResult() {
        var controller = new RandomChangeController(
                new Game(BoardFactory.fromFen("k7/8/1RK5/8/8/8/8/8"), Color.BLACK), new SilentView());
        assertTrue(controller.transform(lastChoice()).isPresent());
        assertEquals(GameStatus.STALEMATE, controller.game().status());
        assertEquals(Color.BLACK, controller.game().sideToMove());
    }

    @Test
    void noEligiblePieceResolvesConsentWithoutChangingThePosition() {
        RoomService bareKings = new RoomService(
                () -> new Game(BoardFactory.fromFen("k7/8/8/8/8/8/8/4K3"), Color.WHITE), 1);
        var white = bareKings.create(true);
        var black = bareKings.join(white.state().room());
        var pending = bareKings.propose(white.state().room(), white.token(), 0);
        var result = bareKings.answer(pending.room(), black.token(), pending.proposal().id(), true);
        assertEquals(pending.board(), result.board());
        assertEquals(0, result.positionVersion());
        assertNull(result.proposal());
        assertTrue(result.announcement().contains("No eligible change"));
    }

    @Test
    void acceptingAndMovingConcurrentlyResolveOnlyOneBoardPosition() throws Exception {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = CompletableFuture.supplyAsync(() -> accept(go, black, pending), pool);
            var b = CompletableFuture.supplyAsync(() -> race(go,
                    () -> rooms.move(pending.room(), white.token(), 0, "e2e4")), pool);
            go.countDown();
            assertEquals(List.of(200, 409), List.of(a.get(), b.get()).stream().sorted().toList());
        }
        var state = rooms.state(pending.room(), white.token());
        assertEquals(1, state.positionVersion());
        assertNull(state.proposal());
        if (state.history().isEmpty()) {
            assertOneValidChange(pending.board(), state.board());
            assertEquals(Color.WHITE, state.turn());
        } else {
            assertEquals(List.of("e2e4"), state.history());
            assertEquals(Color.BLACK, state.turn());
        }
    }

    @Test
    void concurrentProposalsLeaveExactlyOnePendingConsent() throws Exception {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = CompletableFuture.supplyAsync(() -> race(go,
                    () -> rooms.propose(white.state().room(), white.token(), 0)), pool);
            var b = CompletableFuture.supplyAsync(() -> race(go,
                    () -> rooms.propose(black.state().room(), black.token(), 0)), pool);
            go.countDown();
            assertEquals(List.of(200, 409), List.of(a.get(), b.get()).stream().sorted().toList());
        }
        var state = rooms.state(white.state().room(), black.token());
        assertNotNull(state.proposal());
        assertEquals(0, state.positionVersion());
        assertEquals(white.state().board(), state.board());
    }

    @Test
    void simultaneousAcceptAndDeclineResolveTheProposalOnlyOnce() throws Exception {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var pending = rooms.propose(white.state().room(), white.token(), 0);
        String id = pending.proposal().id();
        CountDownLatch go = new CountDownLatch(1);
        int acceptStatus;
        try (var pool = Executors.newFixedThreadPool(2)) {
            var accept = CompletableFuture.supplyAsync(() -> race(go,
                    () -> rooms.answer(pending.room(), black.token(), id, true)), pool);
            var decline = CompletableFuture.supplyAsync(() -> race(go,
                    () -> rooms.answer(pending.room(), black.token(), id, false)), pool);
            go.countDown();
            acceptStatus = accept.get();
            assertEquals(List.of(200, 409), List.of(acceptStatus, decline.get()).stream().sorted().toList());
        }
        var state = rooms.state(pending.room(), white.token());
        assertNull(state.proposal());
        assertEquals(Color.WHITE, state.turn());
        if (acceptStatus == 200) {
            assertEquals(1, state.positionVersion());
            assertOneValidChange(pending.board(), state.board());
        } else {
            assertEquals(0, state.positionVersion());
            assertEquals(pending.board(), state.board());
        }
    }

    @Test
    void anOldAnswerCannotResolveANewerProposalOnTheSamePosition() {
        var white = rooms.create(true);
        var black = rooms.join(white.state().room());
        var first = rooms.propose(white.state().room(), white.token(), 0).proposal();
        rooms.answer(white.state().room(), black.token(), first.id(), false);
        var second = rooms.propose(white.state().room(), white.token(), 0).proposal();
        failure("PROPOSAL_EXPIRED", () -> rooms.answer(white.state().room(), black.token(), first.id(), true));
        assertEquals(second, rooms.state(white.state().room(), white.token()).proposal());
        assertEquals(0, rooms.state(white.state().room(), white.token()).positionVersion());
    }

    private static int race(CountDownLatch go, java.util.function.Supplier<RoomService.State> action) {
        try {
            go.await();
            action.get();
            return 200;
        } catch (RoomService.Failure failure) {
            return failure.status();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(failure);
        }
    }
    private int accept(CountDownLatch go, RoomService.Admission black, RoomService.State pending) {
        try {
            go.await();
            rooms.answer(pending.room(), black.token(), pending.proposal().id(), true);
            return 200;
        } catch (RoomService.Failure failure) {
            return failure.status();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(failure);
        }
    }

    private static void assertOneValidChange(String before, String after) {
        int changed = 0;
        for (int i = 0; i < 64; i++) {
            char a = before.charAt(i), b = after.charAt(i);
            if (a != b) {
                changed++;
                assertNotEquals('.', a);
                assertNotEquals('.', b);
                assertNotEquals('k', Character.toLowerCase(a));
                assertNotEquals('k', Character.toLowerCase(b));
                assertEquals(Character.isUpperCase(a), Character.isUpperCase(b));
                if (i < 8 || i >= 56) assertNotEquals('p', Character.toLowerCase(b));
            }
        }
        assertEquals(1, changed);
    }

    private static boolean isCheck(GameStatus status) {
        return status == GameStatus.CHECK || status == GameStatus.CHECKMATE;
    }

    private static Random firstChoice() {
        return new Random(0) { @Override public int nextInt(int bound) { return 0; } };
    }

    private static Random lastChoice() {
        return new Random(0) { @Override public int nextInt(int bound) { return bound - 1; } };
    }

    private static void failure(String code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(RoomService.Failure.class, action).code());
    }

    private static final class SilentView implements BoardView {
        @Override public void render(Game game) {}
        @Override public void showMessage(String message) {}
        @Override public void start(GameController controller) {}
    }
}