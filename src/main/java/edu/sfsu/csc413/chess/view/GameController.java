package edu.sfsu.csc413.chess.view;

import edu.sfsu.csc413.chess.engine.ChaosRoll;
import edu.sfsu.csc413.chess.engine.Game;
import edu.sfsu.csc413.chess.engine.GameStatus;
import edu.sfsu.csc413.chess.model.Move;

import java.util.List;
import java.util.Optional;

/**
 * Connects the player's decisions to the game: carry out what was asked, then
 * ask the view to redraw.
 *
 * <p>This is the C in MVC. It is the only class that knows about both the
 * {@link Game} and the {@link BoardView}. It holds no game state of its own:
 * the model owns the position, the view owns the display, and the controller
 * owns only the conversation between them.
 *
 * <p>When you are done, this class mentions no {@code Scanner}, no
 * {@code System.out}, no window, and none of the words "undo", "moves", or
 * "quit". Those belong to the view and to {@link PlayerAction#parse}.
 */
public class GameController {

    private final Game game;
    private final BoardView view;
    private boolean quit = false;

    /**
     * True while a Chaos Roll request waits for an answer. This is part of
     * the conversation between the players, not game state, so it lives
     * here and not in {@link Game}. A move or undo that happens cancels it.
     */
    private boolean chaosPending = false;

    public GameController(Game game, BoardView view) {
        this.game = game;
        this.view = view;
    }

    /** The game being played, so a view can read it in order to draw it. */
    public Game game() {
        return game;
    }

    /**
     * Greets the player, draws the opening position, and hands control to the
     * view with {@link BoardView#start}.
     */
    public void start() {
        view.showMessage("Welcome to CSC 413 Chess!");
        view.render(game);
        view.start(this);
    }

    /**
     * The ask-and-handle loop, for views that can wait for input.
     *
     * <p>Asks the view for the next action and handles it, until the player
     * quits or the game is over. A console view calls this from its
     * {@code start}; an event-driven view never calls it.
     */
    public void runLoop() {
        while (!quit && !game.isGameOver()) {
            PlayerAction action = view.nextAction(game);
            handle(action);
        }
    }

    /**
     * Carries out one player action and redraws.
     *
     * <p>Every route into the game goes through here: {@link #runLoop()} calls
     * it, and so will a button's click handler in M7. The handout lists what
     * each of the original four actions does and what the player is told;
     * M9 adds the two Chaos Roll actions.
     *
     * big code smell.... long switch case.... will fix when I stop procrastinating
     * .... until next time.....
     */
    public void handle(PlayerAction action) {
        switch (action) {
            case PlayerAction.Move move -> {
                String notation = move.notation();
                Optional<Move> legal = game.findLegalMove(notation);
                if (legal.isEmpty() && notation.length() == 4) {
                    char letter = Character.toLowerCase(view.promotionChoice(game).symbol());
                    legal = game.findLegalMove(notation + letter);
                }
                if (legal.isPresent()) {
                    game.play(legal.get());
                    chaosPending = false;   // playing on declines a pending roll
                } else {
                    view.showMessage("Not a legal move: '" + notation + "'.");
                }
            }
            case PlayerAction.Undo undo -> {
                if (game.undoLastMove().isEmpty()) {
                    view.showMessage("Nothing to undo.");
                } else {
                    chaosPending = false;
                }
            }
            case PlayerAction.RequestChaos request -> {
                if (game.isGameOver()) {
                    view.showMessage("The game is over.");
                } else {
                    chaosPending = true;
                    view.askChaosConsent();   // returns at once; the answer is a later action
                }
            }
            case PlayerAction.ChaosAnswer answer -> {
                if (!chaosPending) {
                    view.showMessage("No Chaos Roll is waiting for an answer.");
                } else {
                    chaosPending = false;
                    if (!answer.accept()) {
                        view.showMessage("Chaos Roll declined.");
                    } else {
                        ChaosRoll.roll(game).ifPresentOrElse(view::showChaosRoll,
                                () -> view.showMessage("No piece can change without putting a king in check."));
                    }
                }
            }
            case PlayerAction.ShowMoves showMoves -> {
                List<String> moves = game.legalMoves().stream()
                        .map(Move::toString)
                        .sorted()
                        .toList();
                view.showMessage(moves.size() + " legal moves: " + String.join(" ", moves));
            }
            case PlayerAction.Quit q -> {
                quit = true;
                view.showMessage("Goodbye.");
                view.close();
                return;
            }
        }

        view.render(game);

        if (game.isGameOver()) {
            if (game.status() == GameStatus.CHECKMATE) {
                view.showMessage("Checkmate. " + game.sideToMove().opposite() + " wins.");
            } else {
                view.showMessage("Stalemate. The game is a draw.");
            }
            view.close();
        }
    }
}
