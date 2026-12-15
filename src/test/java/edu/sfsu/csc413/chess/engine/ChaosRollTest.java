package edu.sfsu.csc413.chess.engine;

import edu.sfsu.csc413.chess.factory.BoardFactory;
import edu.sfsu.csc413.chess.factory.PieceFactory;
import edu.sfsu.csc413.chess.model.Board;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Piece;
import edu.sfsu.csc413.chess.model.PieceType;
import edu.sfsu.csc413.chess.model.Position;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Chaos Roll is random, so these tests check what must hold on every roll,
 * or use positions where only one piece can change.
 */
class ChaosRollTest {

    private static Board kingsOnly() {
        Board board = new Board();
        board.place(Position.parse("e1"), PieceFactory.create(PieceType.KING, Color.WHITE));
        board.place(Position.parse("e8"), PieceFactory.create(PieceType.KING, Color.BLACK));
        return board;
    }

    private static void put(Board board, String square, PieceType type, Color color) {
        board.place(Position.parse(square), PieceFactory.create(type, color));
    }

    @RepeatedTest(50)
    @DisplayName("a roll changes exactly one square, and reports it truthfully")
    void changesExactlyOneSquare() {
        Game game = new Game();
        String before = game.board().toString();
        Piece[][] snapshot = snapshot(game.board());

        ChaosRoll roll = ChaosRoll.roll(game).orElseThrow();

        int changed = 0;
        for (int f = 0; f < 8; f++) {
            for (int r = 0; r < 8; r++) {
                Piece now = game.board().pieceAt(new Position(f, r));
                Piece was = snapshot[f][r];
                if (now != was) {
                    changed++;
                    assertEquals(roll.square(), new Position(f, r));
                }
            }
        }
        assertEquals(1, changed, "board before:\n" + before);

        Piece now = game.board().pieceAt(roll.square());
        assertEquals(roll.after(), now.type());
        assertEquals(roll.before().color(), now.color());
        assertNotEquals(roll.before().type(), roll.after());
    }

    @RepeatedTest(50)
    @DisplayName("a roll never touches a king, makes a king, or leaves a pawn on the back rank")
    void neverBreaksTheEngine() {
        Game game = new Game();
        ChaosRoll roll = ChaosRoll.roll(game).orElseThrow();

        assertNotEquals(PieceType.KING, roll.before().type());
        assertNotEquals(PieceType.KING, roll.after());
        int rank = roll.square().rank();
        assertFalse(roll.after() == PieceType.PAWN && (rank == 0 || rank == 7));
    }

    @RepeatedTest(50)
    @DisplayName("after a roll neither king is in check")
    void bothKingsStaySafe() {
        // A white rook on d7, beside the black king on e8. As a queen, bishop
        // or pawn it would attack e8, so the only safe change is a knight.
        Board board = kingsOnly();
        put(board, "d7", PieceType.ROOK, Color.WHITE);
        Game game = new Game(board, Color.WHITE);

        ChaosRoll roll = ChaosRoll.roll(game).orElseThrow();

        assertEquals(PieceType.KNIGHT, roll.after());
        assertFalse(MoveGenerator.isInCheck(game.board(), Color.WHITE));
        assertFalse(MoveGenerator.isInCheck(game.board(), Color.BLACK));
    }

    @Test
    @DisplayName("with only kings on the board there is nothing to roll")
    void nothingToRoll() {
        Game game = new Game(kingsOnly(), Color.WHITE);
        String before = game.board().toString();

        assertEquals(Optional.empty(), ChaosRoll.roll(game));
        assertEquals(before, game.board().toString());
    }

    @Test
    @DisplayName("changing a corner rook removes that castling right")
    void cornerRookLosesCastling() {
        Board board = kingsOnly();
        put(board, "a1", PieceType.ROOK, Color.WHITE);    // the only piece that can change
        Game game = new Game(board, Color.WHITE);
        assertTrue((game.castlingRights() & Game.WQ) != 0);

        ChaosRoll roll = ChaosRoll.roll(game).orElseThrow();

        assertEquals(Position.parse("a1"), roll.square());
        assertEquals(0, game.castlingRights() & Game.WQ);
        assertTrue(game.legalMoves().stream().noneMatch(m -> m.toString().equals("e1c1")));
    }

    @RepeatedTest(30)
    @DisplayName("changing the pawn that just moved two squares removes en passant")
    void enPassantPawnLosesEnPassant() {
        Board board = kingsOnly();
        put(board, "e2", PieceType.PAWN, Color.WHITE);
        put(board, "d4", PieceType.PAWN, Color.BLACK);
        Game game = new Game(board, Color.WHITE);
        game.play(game.findLegalMove("e2e4").orElseThrow());
        assertTrue(game.enPassantSquare().isPresent());

        ChaosRoll roll = ChaosRoll.roll(game).orElseThrow();

        boolean changedTheVictim = roll.square().equals(Position.parse("e4"));
        assertEquals(!changedTheVictim, game.enPassantSquare().isPresent());
    }

    @Test
    @DisplayName("undo stops at a roll, but works for moves made after it")
    void undoStopsAtTheRoll() {
        Game game = new Game();
        game.play(game.findLegalMove("g1f3").orElseThrow());
        game.replacePiece(Position.parse("f3"), PieceType.BISHOP);

        assertEquals(Optional.empty(), game.undoLastMove());
        assertEquals(PieceType.BISHOP, game.board().pieceAt(Position.parse("f3")).type());

        game.play(game.findLegalMove("e7e5").orElseThrow());
        assertTrue(game.undoLastMove().isPresent());
        assertEquals(Optional.empty(), game.undoLastMove());
    }

    // ---- replacePiece, exactly (moved here from the online RandomChangeTest) ----

    private static List<String> moves(Game game) {
        return game.legalMoves().stream().map(Object::toString).toList();
    }

    @Test
    @DisplayName("a changed corner rook loses only its own castling right")
    void cornerRookLosesOnlyItsOwnRight() {
        Game game = new Game(BoardFactory.fromFen("r3k2r/8/8/8/8/8/8/R3K2R"), Color.WHITE);
        assertEquals(15, game.castlingRights());

        game.replacePiece(Position.parse("a1"), PieceType.BISHOP);

        assertEquals(Game.WK | Game.BK | Game.BQ, game.castlingRights());
        assertTrue(moves(game).contains("e1g1"));
        assertFalse(moves(game).contains("e1c1"));
    }

    @Test
    @DisplayName("castling rights already lost stay lost after a change")
    void lostRightsStayLost() {
        Game game = new Game(BoardFactory.fromFen("r3k2r/8/8/8/8/8/8/R3K2R"), Color.WHITE, 0, null);

        game.replacePiece(Position.parse("a8"), PieceType.KNIGHT);

        assertEquals(0, game.castlingRights());
        assertFalse(moves(game).contains("e1g1"));
    }

    @Test
    @DisplayName("a changed double-pushed pawn can no longer be taken en passant")
    void changedEnPassantPawn() {
        Game game = new Game(BoardFactory.fromFen("4k3/8/8/3pP3/8/8/8/4K3"), Color.WHITE, 0, Position.parse("d6"));
        assertTrue(moves(game).contains("e5d6"));

        game.replacePiece(Position.parse("d5"), PieceType.KNIGHT);

        assertTrue(game.enPassantSquare().isEmpty());
        assertFalse(moves(game).contains("e5d6"));
    }

    @Test
    @DisplayName("en passant survives a change somewhere else")
    void enPassantSurvivesElsewhere() {
        Game game = new Game(BoardFactory.fromFen("4k3/8/8/3pP3/8/8/8/4K3"), Color.WHITE, 0, Position.parse("d6"));

        game.replacePiece(Position.parse("e5"), PieceType.KNIGHT);

        assertEquals(Position.parse("d6"), game.enPassantSquare().orElseThrow());
    }

    @Test
    @DisplayName("a change may leave stalemate, and the turn does not pass")
    void stalemateIsAllowed() {
        Game game = new Game(BoardFactory.fromFen("k7/8/1RK5/8/8/8/8/8"), Color.BLACK);

        game.replacePiece(Position.parse("b6"), PieceType.QUEEN);

        assertEquals(GameStatus.STALEMATE, game.status());
        assertEquals(Color.BLACK, game.sideToMove());
    }

    @Test
    @DisplayName("replacePiece refuses to touch a king")
    void replacePieceRefusesKings() {
        Game game = new Game();
        assertThrows(IllegalArgumentException.class,
                () -> game.replacePiece(Position.parse("e1"), PieceType.QUEEN));
        assertThrows(IllegalArgumentException.class,
                () -> game.replacePiece(Position.parse("d1"), PieceType.KING));
    }

    private static Piece[][] snapshot(Board board) {
        Piece[][] squares = new Piece[8][8];
        for (int f = 0; f < 8; f++) {
            for (int r = 0; r < 8; r++) {
                squares[f][r] = board.pieceAt(new Position(f, r));
            }
        }
        return squares;
    }
}
