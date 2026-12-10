package edu.sfsu.csc413.chess.engine;

import edu.sfsu.csc413.chess.factory.BoardFactory;
import edu.sfsu.csc413.chess.model.Board;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Position;

/** Loads a Game from a FEN string, including castling rights and the en passant square. */
public final class Fen {

    private Fen() {
    }

    public static Game load(String fen) {
        String[] fields = fen.trim().split("\s+");
        Board board = BoardFactory.fromFen(fields[0]);
        Color side = fields.length > 1 && fields[1].equals("b") ? Color.BLACK : Color.WHITE;
        int rights = 0;
        String castling = fields.length > 2 ? fields[2] : "-";
        if (castling.contains("K")) rights |= Game.WK;
        if (castling.contains("Q")) rights |= Game.WQ;
        if (castling.contains("k")) rights |= Game.BK;
        if (castling.contains("q")) rights |= Game.BQ;
        Position ep = fields.length > 3 && !fields[3].equals("-") ? Position.parse(fields[3]) : null;
        return new Game(board, side, rights, ep);
    }
}
