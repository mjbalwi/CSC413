package edu.sfsu.csc413.chess.view;

import edu.sfsu.csc413.chess.engine.ChaosRoll;
import edu.sfsu.csc413.chess.engine.Game;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How the controller runs the Chaos Roll conversation: request, then accept or decline. */
class ChaosControllerTest {

    /** Replays typed lines and remembers what it was told, including rolls as data. */
    private static class RecordingView implements BoardView {
        private final Deque<PlayerAction> script = new ArrayDeque<>();
        final List<String> messages = new ArrayList<>();
        final List<ChaosRoll> rolls = new ArrayList<>();
        int consentRequests;

        RecordingView(String... typed) {
            for (String line : typed) {
                script.add(PlayerAction.parse(line));
            }
        }

        @Override public void render(Game game) {}
        @Override public void showMessage(String message) { messages.add(message); }
        @Override public void start(GameController controller) { controller.runLoop(); }
        @Override public PlayerAction nextAction(Game game) {
            return script.isEmpty() ? new PlayerAction.Quit() : script.poll();
        }
        @Override public void askChaosConsent() { consentRequests++; }
        @Override public void showChaosRoll(ChaosRoll roll) { rolls.add(roll); }

        boolean said(String fragment) {
            return messages.stream().anyMatch(m -> m.contains(fragment));
        }
    }

    private static RecordingView play(Game game, String... typed) {
        RecordingView view = new RecordingView(typed);
        new GameController(game, view).start();
        return view;
    }

    @Test
    @DisplayName("the new words parse to the new actions")
    void parsesChaosWords() {
        assertInstanceOf(PlayerAction.RequestChaos.class, PlayerAction.parse("chaos"));
        assertEquals(new PlayerAction.ChaosAnswer(true), PlayerAction.parse("Accept"));
        assertEquals(new PlayerAction.ChaosAnswer(false), PlayerAction.parse("decline"));
    }

    @Test
    @DisplayName("request then accept rolls once, and the view gets the roll as data")
    void acceptRolls() {
        Game game = new Game();
        String before = game.board().toString();

        RecordingView view = play(game, "chaos", "accept");

        assertEquals(1, view.consentRequests);
        assertEquals(1, view.rolls.size());
        assertNotEquals(before, game.board().toString());
        assertTrue(game.history().isEmpty(), "a roll is not a move");
    }

    @Test
    @DisplayName("request then decline leaves the board alone")
    void declineDoesNothing() {
        Game game = new Game();
        String before = game.board().toString();

        RecordingView view = play(game, "chaos", "decline");

        assertTrue(view.rolls.isEmpty());
        assertTrue(view.said("declined"));
        assertEquals(before, game.board().toString());
    }

    @Test
    @DisplayName("an answer with nothing pending is refused")
    void answerWithoutRequest() {
        RecordingView view = play(new Game(), "accept");

        assertTrue(view.rolls.isEmpty());
        assertTrue(view.said("No Chaos Roll is waiting"));
    }

    @Test
    @DisplayName("playing a move instead of answering declines the request")
    void moveCancelsRequest() {
        RecordingView view = play(new Game(), "chaos", "e2e4", "accept");

        assertTrue(view.rolls.isEmpty());
        assertTrue(view.said("No Chaos Roll is waiting"));
    }

    @Test
    @DisplayName("an illegal move attempt does not cancel the request")
    void illegalMoveKeepsRequest() {
        RecordingView view = play(new Game(), "chaos", "e2e5", "accept");

        assertTrue(view.said("Not a legal move"));
        assertEquals(1, view.rolls.size());
    }

    @Test
    @DisplayName("a successful undo cancels the request; a refused one does not")
    void undoCancelsOnlyWhenItHappens() {
        RecordingView refused = play(new Game(), "chaos", "undo", "accept");
        assertEquals(1, refused.rolls.size());

        RecordingView undone = play(new Game(), "e2e4", "chaos", "undo", "accept");
        assertTrue(undone.rolls.isEmpty());
    }

    @Test
    @DisplayName("the default showChaosRoll turns the data into a sentence")
    void defaultSentence() {
        List<String> shown = new ArrayList<>();
        BoardView plain = new BoardView() {
            @Override public void render(Game game) {}
            @Override public void showMessage(String message) { shown.add(message); }
            @Override public void start(GameController controller) {}
        };
        Game game = new Game();
        GameController controller = new GameController(game, plain);

        controller.handle(new PlayerAction.RequestChaos());
        controller.handle(new PlayerAction.ChaosAnswer(true));

        assertTrue(shown.stream().anyMatch(m -> m.contains("Opponent: type 'accept'")));
        assertTrue(shown.stream().anyMatch(m -> m.matches("(White|Black) \\w+ on [a-h][1-8] became a \\w+\\.")),
                shown.toString());
    }
}
