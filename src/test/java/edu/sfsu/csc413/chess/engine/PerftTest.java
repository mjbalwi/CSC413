package edu.sfsu.csc413.chess.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PerftTest {

    static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    static final String KIWIPETE = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1";
    static final String POSITION3 = "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1";

    @ParameterizedTest(name = "{0} depth {1} = {2}")
    @CsvSource({
            "start, 1, 20",
            "start, 2, 400",
            "start, 3, 8902",
            "start, 4, 197281",
            "kiwipete, 1, 48",
            "kiwipete, 2, 2039",
            "kiwipete, 3, 97862",
            "position3, 1, 14",
            "position3, 2, 191",
            "position3, 3, 2812",
            "position3, 4, 43238",
    })
    void perftMatchesPublishedCounts(String name, int depth, long expected) {
        String fen = switch (name) {
            case "start" -> START;
            case "kiwipete" -> KIWIPETE;
            default -> POSITION3;
        };
        Game game = Fen.load(fen);
        String boardBefore = game.board().toString();
        assertEquals(expected, Perft.count(game, depth));
        assertEquals(boardBefore, game.board().toString());
        assertEquals(0, game.history().size());
    }
}
