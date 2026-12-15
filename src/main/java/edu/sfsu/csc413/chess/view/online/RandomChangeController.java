package edu.sfsu.csc413.chess.view.online;

import edu.sfsu.csc413.chess.engine.Game;
import edu.sfsu.csc413.chess.engine.GameStatus;
import edu.sfsu.csc413.chess.factory.PieceFactory;
import edu.sfsu.csc413.chess.model.Board;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Piece;
import edu.sfsu.csc413.chess.model.PieceType;
import edu.sfsu.csc413.chess.model.Position;
import edu.sfsu.csc413.chess.view.BoardView;
import edu.sfsu.csc413.chess.view.GameController;
import edu.sfsu.csc413.chess.view.PlayerAction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.random.RandomGenerator;

/** Optional variant controller. Normal moves still go through the original controller. */
public final class RandomChangeController {
    private final BoardView view;
    private Game game;
    private GameController standard;

    public RandomChangeController(Game game, BoardView view) {
        this.game = game;
        this.view = view;
        standard = new GameController(game, view);
        standard.start();
    }

    public Game game() { return game; }

    public void move(String notation) {
        standard.handle(new PlayerAction.Move(notation));
    }

    /** Choose a piece uniformly among those with a safe change, then a safe type uniformly. */
    public Optional<String> transform(RandomGenerator random) {
        List<Choice> pieces = safeChoices();
        if (pieces.isEmpty()) return Optional.empty();
        Choice chosen = pieces.get(random.nextInt(pieces.size()));
        Replacement replacement = chosen.replacements().get(random.nextInt(chosen.replacements().size()));
        Piece before = game.board().pieceAt(chosen.position());
        String side = before.color() == Color.WHITE ? "White" : "Black";
        String announcement = side + " " + before.type().name().toLowerCase(Locale.ROOT)
                + " on " + chosen.position() + " became a "
                + replacement.type().name().toLowerCase(Locale.ROOT) + ".";
        // The original engine has no setup/edit action. Swap in a separately built Game;
        // standard Game/Board/MoveGenerator behavior is never altered by this variant.
        game = replacement.game();
        standard = new GameController(game, view);
        view.render(game);
        return Optional.of(announcement);
    }

    private List<Choice> safeChoices() {
        List<Choice> choices = new ArrayList<>();
        for (int rank = 0; rank < 8; rank++) {
            for (int file = 0; file < 8; file++) {
                Position position = new Position(file, rank);
                Piece piece = game.board().pieceAt(position);
                if (piece == null || piece.type() == PieceType.KING) continue;
                List<Replacement> replacements = new ArrayList<>();
                for (PieceType type : PieceType.values()) {
                    if (type == PieceType.KING || type == piece.type()) continue;
                    if (type == PieceType.PAWN && (rank == 0 || rank == 7)) continue;
                    Game candidate = replacementAt(position, type);
                    if (bothKingsSafe(candidate)) replacements.add(new Replacement(type, candidate));
                }
                if (!replacements.isEmpty()) choices.add(new Choice(position, List.copyOf(replacements)));
            }
        }
        return choices;
    }

    private Game replacementAt(Position changed, PieceType type) {
        Board copy = new Board();
        for (int rank = 0; rank < 8; rank++) {
            for (int file = 0; file < 8; file++) {
                Position position = new Position(file, rank);
                Piece piece = game.board().pieceAt(position);
                if (piece != null) {
                    copy.place(position, PieceFactory.create(
                            position.equals(changed) ? type : piece.type(), piece.color()));
                }
            }
        }
        // Keep what the board cannot show. A changed corner rook loses its castling right,
        // and a changed pawn that just moved two squares can no longer be taken en passant.
        int rights = game.castlingRights() & ~castlingRightOf(changed);
        Position enPassant = game.enPassantSquare()
                .filter(square -> !changed.equals(enPassantVictim(square)))
                .orElse(null);
        return new Game(copy, game.sideToMove(), rights, enPassant);
    }

    /** Bits match Game's castling rights: 1 = White king side, 2 = White queen side, 4 and 8 for Black. */
    private static int castlingRightOf(Position square) {
        return switch (square.toString()) {
            case "h1" -> 1;
            case "a1" -> 2;
            case "h8" -> 4;
            case "a8" -> 8;
            default -> 0;
        };
    }

    /** The pawn that moved two squares sits beside the en passant square, on rank 4 or 5. */
    private static Position enPassantVictim(Position square) {
        return new Position(square.file(), square.rank() == 2 ? 3 : 4);
    }

    private static boolean bothKingsSafe(Game candidate) {
        GameStatus white = new Game(candidate.board(), Color.WHITE).status();
        GameStatus black = new Game(candidate.board(), Color.BLACK).status();
        return white != GameStatus.CHECK && white != GameStatus.CHECKMATE
                && black != GameStatus.CHECK && black != GameStatus.CHECKMATE;
    }

    private record Choice(Position position, List<Replacement> replacements) {}
    private record Replacement(PieceType type, Game game) {}
}
