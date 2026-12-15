package edu.sfsu.csc413.chess.engine;

import edu.sfsu.csc413.chess.factory.BoardFactory;
import edu.sfsu.csc413.chess.factory.PieceFactory;
import edu.sfsu.csc413.chess.model.Board;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Move;
import edu.sfsu.csc413.chess.model.Piece;
import edu.sfsu.csc413.chess.model.PieceType;
import edu.sfsu.csc413.chess.model.Position;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;

/**
 * A game of chess. Besides the board, the game remembers what the board
 * cannot show: castling rights and the en passant square.
 */
public class Game {

    /** Castling right bits. */
    static final int WK = 1, WQ = 2, BK = 4, BQ = 8;

    private final Board board;
    private final List<Move> history = new ArrayList<>();
    private Color sideToMove;
    private int castlingRights;
    private Position enPassantSquare;

    /** State before each move in history, so undo can restore it. */
    private record Saved(int castlingRights, Position enPassantSquare, boolean enPassant) {
    }

    private final Deque<Saved> saved = new ArrayDeque<>();

    /**
     * History size at the last {@link #replacePiece}. Undo stops here: the
     * moves before it hold the pieces as they were before the change, so
     * undoing them would quietly undo part of the change too.
     */
    private int undoFloor = 0;

    public Game() {
        this(BoardFactory.standard(), Color.WHITE);
    }

    /** A game on this board. Castling rights are inferred from unmoved kings and rooks. */
    public Game(Board board, Color sideToMove) {
        this(board, sideToMove, inferRights(board), null);
    }

    public Game(Board board, Color sideToMove, int castlingRights, Position enPassantSquare) {
        this.board = board;
        this.sideToMove = sideToMove;
        this.castlingRights = castlingRights;
        this.enPassantSquare = enPassantSquare;
    }

    private static int inferRights(Board board) {
        int rights = 0;
        if (is(board, "e1", PieceType.KING, Color.WHITE)) {
            if (is(board, "h1", PieceType.ROOK, Color.WHITE)) rights |= WK;
            if (is(board, "a1", PieceType.ROOK, Color.WHITE)) rights |= WQ;
        }
        if (is(board, "e8", PieceType.KING, Color.BLACK)) {
            if (is(board, "h8", PieceType.ROOK, Color.BLACK)) rights |= BK;
            if (is(board, "a8", PieceType.ROOK, Color.BLACK)) rights |= BQ;
        }
        return rights;
    }

    private static boolean is(Board board, String square, PieceType type, Color color) {
        Piece p = board.pieceAt(Position.parse(square));
        return p != null && p.type() == type && p.color() == color;
    }

    public Board board() {
        return board;
    }

    public Color sideToMove() {
        return sideToMove;
    }

    public List<Move> history() {
        return List.copyOf(history);
    }

    public int castlingRights() {
        return castlingRights;
    }

    public Optional<Position> enPassantSquare() {
        return Optional.ofNullable(enPassantSquare);
    }

    public List<Move> legalMoves() {
        List<Move> moves = new ArrayList<>(MoveGenerator.legalMoves(board, sideToMove));
        addEnPassant(moves);
        addCastles(moves);
        return moves;
    }

    private void addEnPassant(List<Move> moves) {
        if (enPassantSquare == null) {
            return;
        }
        int dir = sideToMove.pawnDirection();
        Position victimSquare = enPassantSquare.offsetOrNull(0, -dir);
        Piece victim = board.pieceAt(victimSquare);
        for (int df : new int[] { -1, 1 }) {
            Position from = victimSquare.offsetOrNull(df, 0);
            if (from == null) continue;
            Piece p = board.pieceAt(from);
            if (p == null || p.type() != PieceType.PAWN || p.color() != sideToMove) continue;
            Move move = Move.capture(from, enPassantSquare, p, victim);
            applyToBoard(move);
            boolean legal = !MoveGenerator.isInCheck(board, sideToMove);
            undoOnBoard(move, true);
            if (legal) moves.add(move);
        }
    }

    private void addCastles(List<Move> moves) {
        boolean white = sideToMove == Color.WHITE;
        int rank = white ? 0 : 7;
        Position kingFrom = new Position(4, rank);
        Piece king = board.pieceAt(kingFrom);
        if (king == null || king.type() != PieceType.KING || king.color() != sideToMove) return;
        Color enemy = sideToMove.opposite();
        int kingSide = white ? WK : BK;
        int queenSide = white ? WQ : BQ;
        boolean checked = false, inCheck = false;
        if ((castlingRights & kingSide) != 0
                && empty(rank, 5, 6) && rookAt(7, rank)) {
            inCheck = MoveGenerator.isInCheck(board, sideToMove);
            checked = true;
            if (!inCheck
                    && !MoveGenerator.isAttacked(board, new Position(5, rank), enemy)
                    && !MoveGenerator.isAttacked(board, new Position(6, rank), enemy)) {
                moves.add(Move.quiet(kingFrom, new Position(6, rank), king));
            }
        }
        if ((castlingRights & queenSide) != 0
                && empty(rank, 1, 3) && rookAt(0, rank)) {
            if (!checked) inCheck = MoveGenerator.isInCheck(board, sideToMove);
            if (!inCheck
                    && !MoveGenerator.isAttacked(board, new Position(3, rank), enemy)
                    && !MoveGenerator.isAttacked(board, new Position(2, rank), enemy)) {
                moves.add(Move.quiet(kingFrom, new Position(2, rank), king));
            }
        }
    }

    private boolean empty(int rank, int fromFile, int toFile) {
        for (int f = fromFile; f <= toFile; f++) {
            if (!board.isEmpty(new Position(f, rank))) return false;
        }
        return true;
    }

    private boolean rookAt(int file, int rank) {
        Piece p = board.pieceAt(new Position(file, rank));
        return p != null && p.type() == PieceType.ROOK && p.color() == sideToMove;
    }

    private static boolean isCastle(Move move) {
        return move.moved().type() == PieceType.KING
                && Math.abs(move.to().file() - move.from().file()) == 2;
    }

    /** Applies a move to the board, including the rook of a castle and the pawn taken en passant. */
    private boolean applyToBoard(Move move) {
        boolean ep = move.moved().type() == PieceType.PAWN && move.isCapture()
                && board.isEmpty(move.to());
        board.apply(move);
        if (ep) {
            board.place(new Position(move.to().file(), move.from().rank()), null);
        }
        if (isCastle(move)) {
            int rank = move.from().rank();
            boolean kingSide = move.to().file() == 6;
            Position rookFrom = new Position(kingSide ? 7 : 0, rank);
            Position rookTo = new Position(kingSide ? 5 : 3, rank);
            board.place(rookTo, board.pieceAt(rookFrom));
            board.place(rookFrom, null);
        }
        return ep;
    }

    private void undoOnBoard(Move move, boolean ep) {
        board.undo(move);
        if (ep) {
            board.place(move.to(), null);
            board.place(new Position(move.to().file(), move.from().rank()), move.captured());
        }
        if (isCastle(move)) {
            int rank = move.from().rank();
            boolean kingSide = move.to().file() == 6;
            Position rookFrom = new Position(kingSide ? 7 : 0, rank);
            Position rookTo = new Position(kingSide ? 5 : 3, rank);
            board.place(rookFrom, board.pieceAt(rookTo));
            board.place(rookTo, null);
        }
    }

    public Optional<Move> findLegalMove(String notation) {
        for (Move move : legalMoves()) {
            if (move.toString().equalsIgnoreCase(notation)) {
                return Optional.of(move);
            }
        }
        return Optional.empty();
    }

    public void play(Move move) {
        if (!legalMoves().contains(move)) {
            throw new IllegalArgumentException("Illegal move: " + move);
        }
        Saved before = new Saved(castlingRights, enPassantSquare, false);
        boolean ep = applyToBoard(move);
        saved.push(new Saved(before.castlingRights(), before.enPassantSquare(), ep));
        history.add(move);
        updateRights(move);
        enPassantSquare = null;
        if (move.moved().type() == PieceType.PAWN
                && Math.abs(move.to().rank() - move.from().rank()) == 2) {
            enPassantSquare = new Position(move.from().file(),
                    (move.from().rank() + move.to().rank()) / 2);
        }
        sideToMove = sideToMove.opposite();
    }

    private void updateRights(Move move) {
        castlingRights &= ~rightsTouching(move.from());
        castlingRights &= ~rightsTouching(move.to());
    }

    private static int rightsTouching(Position p) {
        return switch (p.toString()) {
            case "e1" -> WK | WQ;
            case "h1" -> WK;
            case "a1" -> WQ;
            case "e8" -> BK | BQ;
            case "h8" -> BK;
            case "a8" -> BQ;
            default -> 0;
        };
    }

    /**
     * Turns the piece on {@code square} into a piece of {@code type}, same
     * colour, and keeps what the board cannot show in step: a changed corner
     * rook loses its castling right, and a changed pawn that just moved two
     * squares can no longer be taken en passant. Not a move: it is not in
     * history and cannot be undone. Package-private so only the engine (for
     * example {@link ChaosRoll}) can call it.
     */
    void replacePiece(Position square, PieceType type) {
        Piece old = board.pieceAt(square);
        if (old == null || old.type() == PieceType.KING || type == PieceType.KING) {
            throw new IllegalArgumentException("Cannot replace " + old + " on " + square + " with " + type);
        }
        board.place(square, PieceFactory.create(type, old.color()));
        castlingRights &= ~rightsTouching(square);
        if (enPassantSquare != null
                && square.equals(enPassantSquare.offsetOrNull(0, -sideToMove.pawnDirection()))) {
            enPassantSquare = null;
        }
        undoFloor = history.size();
    }

    /** Takes back the last move, but never a move made before a {@link #replacePiece}. */
    public Optional<Move> undoLastMove() {
        if (history.size() <= undoFloor) {
            return Optional.empty();
        }
        Move move = history.removeLast();
        Saved s = saved.pop();
        castlingRights = s.castlingRights();
        enPassantSquare = s.enPassantSquare();
        undoOnBoard(move, s.enPassant());
        sideToMove = sideToMove.opposite();
        return Optional.of(move);
    }

    public GameStatus status() {
        boolean inCheck = MoveGenerator.isInCheck(board, sideToMove);
        boolean hasMoves = !legalMoves().isEmpty();
        if (inCheck) {
            return hasMoves ? GameStatus.CHECK : GameStatus.CHECKMATE;
        }
        return hasMoves ? GameStatus.IN_PROGRESS : GameStatus.STALEMATE;
    }

    public boolean isGameOver() {
        return status().isGameOver();
    }
}
