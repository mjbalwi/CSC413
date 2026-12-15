package edu.sfsu.csc413.chess.engine;

import edu.sfsu.csc413.chess.factory.PieceFactory;
import edu.sfsu.csc413.chess.model.Board;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Piece;
import edu.sfsu.csc413.chess.model.PieceType;
import edu.sfsu.csc413.chess.model.Position;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The Chaos Roll variant: one random non-king piece becomes a random other
 * type of the same colour.
 *
 * <p>The record is the result, which is facts only: which square, what was there,
 * and what it became. Turning that into a sentence, a highlight, or JSON is
 * the view's job. {@link #roll(Game)} is the action that produces it.
 *
 * <p>A change is allowed only if it keeps the engine sound and fair: kings
 * never change and nothing becomes a king, no pawn ends up on rank 1 or 8,
 * and neither king is in check afterwards.
 */
public record ChaosRoll(Position square, Piece before, PieceType after) {

    /**
     * Picks a piece uniformly among those that have at least one allowed
     * change, then one of its allowed types uniformly, and applies it.
     * Empty if no piece has an allowed change.
     */
    public static Optional<ChaosRoll> roll(Game game) {
        Board board = game.board();
        List<Candidate> candidates = new ArrayList<>();
        for (int rank = 0; rank < Position.BOARD_SIZE; rank++) {
            for (int file = 0; file < Position.BOARD_SIZE; file++) {
                Position square = new Position(file, rank);
                Piece piece = board.pieceAt(square);
                if (piece == null || piece.type() == PieceType.KING) continue;
                List<PieceType> types = allowedTypes(board, square, piece);
                if (!types.isEmpty()) candidates.add(new Candidate(square, piece, types));
            }
        }
        if (candidates.isEmpty()) return Optional.empty();

        ThreadLocalRandom random = ThreadLocalRandom.current();
        Candidate picked = candidates.get(random.nextInt(candidates.size()));
        PieceType after = picked.types().get(random.nextInt(picked.types().size()));

        game.replacePiece(picked.square(), after);
        return Optional.of(new ChaosRoll(picked.square(), picked.piece(), after));
    }

    /** A piece that can change, and every type it may become. */
    private record Candidate(Position square, Piece piece, List<PieceType> types) {}

    /** The types this piece may become without breaking a rule above. */
    private static List<PieceType> allowedTypes(Board board, Position square, Piece piece) {
        List<PieceType> types = new ArrayList<>();
        boolean backRank = square.rank() == 0 || square.rank() == Position.BOARD_SIZE - 1;
        for (PieceType type : PieceType.values()) {
            if (type == PieceType.KING || type == piece.type()) continue;
            if (type == PieceType.PAWN && backRank) continue;
            if (bothKingsSafeWith(board, square, PieceFactory.create(type, piece.color()))) {
                types.add(type);
            }
        }
        return types;
    }

    /** Tries the change on the board, checks both kings, and puts the piece back. */
    private static boolean bothKingsSafeWith(Board board, Position square, Piece replacement) {
        Piece original = board.pieceAt(square);
        board.place(square, replacement);
        try {
            return !MoveGenerator.isInCheck(board, Color.WHITE)
                    && !MoveGenerator.isInCheck(board, Color.BLACK);
        } finally {
            board.place(square, original);
        }
    }
}
