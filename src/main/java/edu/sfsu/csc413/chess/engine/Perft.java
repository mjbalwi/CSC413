package edu.sfsu.csc413.chess.engine;

import edu.sfsu.csc413.chess.model.Move;
import java.util.List;

/** Counts the leaf nodes of the legal move tree to a fixed depth. */
public final class Perft {

    private Perft() {
    }

    public static long count(Game game, int depth) {
        if (depth == 0) {
            return 1;
        }
        List<Move> moves = List.copyOf(game.legalMoves());
        if (depth == 1) {
            return moves.size();
        }
        long total = 0;
        for (Move move : moves) {
            game.play(move);
            total += count(game, depth - 1);
            game.undoLastMove();
        }
        return total;
    }
}
