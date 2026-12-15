package edu.sfsu.csc413.chess.view.online;

import edu.sfsu.csc413.chess.engine.ChaosRoll;
import edu.sfsu.csc413.chess.engine.Game;
import edu.sfsu.csc413.chess.engine.GameStatus;
import edu.sfsu.csc413.chess.model.Color;
import edu.sfsu.csc413.chess.model.Move;
import edu.sfsu.csc413.chess.model.Piece;
import edu.sfsu.csc413.chess.model.Position;
import edu.sfsu.csc413.chess.view.BoardView;
import edu.sfsu.csc413.chess.view.GameController;
import edu.sfsu.csc413.chess.view.PlayerAction;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** In-memory rooms. Each room serializes every access to its mutable engine. */
public final class RoomService {
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Supplier<Game> games;
    private final int capacity;

    public RoomService() {
        this(Game::new, 1000);
    }

    RoomService(Supplier<Game> games, int capacity) {
        this.games = games;
        this.capacity = capacity;
    }

    /** Admission tokens are returned only to the client claiming that seat. */
    public record Admission(String token, State state) {}

    /** Board characters run a1..h1, then a2..h2, up to h8; '.' means empty. */
    public record State(String room, Color you, boolean ready, long version,
                        long positionVersion, Color turn, GameStatus status, String board,
                        List<String> legalMoves, List<String> history, String message,
                        boolean randomChanges, Proposal proposal, String announcement) {}

    public record Proposal(String id, Color proposedBy, long positionVersion) {}

    public static final class Failure extends RuntimeException {
        private final int status;
        private final String code;

        Failure(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }

        public int status() { return status; }
        public String code() { return code; }
    }

    // Creation alone needs a registry lock, to enforce capacity and code uniqueness.
    public Admission create() {
        return create(false);
    }

    public synchronized Admission create(boolean randomChanges) {
        if (rooms.size() >= capacity) {
            throw new Failure(503, "ROOM_LIMIT", "The server's room limit has been reached.");
        }
        String code;
        do {
            StringBuilder candidate = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                candidate.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
            }
            code = candidate.toString();
        } while (rooms.containsKey(code));
        String token = newToken();
        Room room = new Room(code, token, games.get(), randomChanges);
        rooms.put(code, room);
        return new Admission(token, room.state(token));
    }

    public Admission join(String code) {
        return room(code).join(newToken());
    }

    public State state(String code, String token) {
        return room(code).state(token);
    }

    public State move(String code, String token, long positionVersion, String notation) {
        return room(code).move(token, positionVersion, notation);
    }

    public State propose(String code, String token, long positionVersion) {
        return room(code).propose(token, positionVersion, newToken());
    }

    public State answer(String code, String token, String proposalId, boolean accept) {
        return room(code).answer(token, proposalId, accept);
    }

    private Room room(String code) {
        Room room = rooms.get(code);
        if (room == null) throw new Failure(404, "ROOM_NOT_FOUND", "Room not found.");
        return room;
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static final class Room {
        private final String code;
        private final String whiteToken;
        private String blackToken;
        private final Messages view = new Messages();
        private final GameController controller;
        private final boolean randomChanges;
        private Proposal proposal;
        private String announcement = "";
        private long version;
        private long positionVersion;

        Room(String code, String whiteToken, Game game, boolean randomChanges) {
            this.code = code;
            this.whiteToken = whiteToken;
            this.randomChanges = randomChanges;
            controller = new GameController(game, view);
            controller.start();
        }

        synchronized Admission join(String token) {
            if (blackToken != null) throw new Failure(409, "ROOM_FULL", "Both seats are taken.");
            blackToken = token;
            version++;
            return new Admission(token, snapshot(Color.BLACK));
        }

        synchronized State state(String token) {
            return snapshot(seat(token));
        }

        synchronized State move(String token, long expectedPosition, String notation) {
            Color player = seat(token);
            Game game = controller.game();
            if (blackToken == null) throw new Failure(409, "WAITING", "Wait for an opponent to join.");
            if (game.status().isGameOver()) throw new Failure(409, "GAME_OVER", "The game has ended.");
            if (player != game.sideToMove()) throw new Failure(409, "WRONG_TURN", "It is not your turn.");
            if (expectedPosition != positionVersion) {
                throw new Failure(409, "STALE_POSITION", "The position changed. Refresh and try again.");
            }
            if (notation == null || !notation.matches("[a-h][1-8][a-h][1-8][qrbn]?")) {
                throw new Failure(400, "BAD_MOVE", "Use a move such as e2e4 or e7e8q.");
            }
            int before = game.history().size();
            String previousMessage = view.message;
            view.message = "";
            controller.handle(new PlayerAction.Move(notation));
            if (game.history().size() == before) {
                String rejection = view.message;
                view.message = previousMessage;
                throw new Failure(400, "ILLEGAL_MOVE", rejection);
            }
            if (proposal != null) announcement = "The pending random change was canceled by a move.";
            proposal = null;
            positionVersion++;
            version++;
            return snapshot(player);
        }

        synchronized State propose(String token, long expectedPosition, String id) {
            Color player = seat(token);
            requireVariant();
            if (expectedPosition != positionVersion) {
                throw new Failure(409, "STALE_POSITION", "The position changed. Refresh and try again.");
            }
            if (proposal != null) throw new Failure(409, "PROPOSAL_PENDING", "A proposal is already pending.");
            proposal = new Proposal(id, player, positionVersion);
            controller.handle(new PlayerAction.RequestChaos());
            version++;
            return snapshot(player);
        }

        synchronized State answer(String token, String id, boolean accept) {
            Color player = seat(token);
            requireVariant();
            if (proposal == null || !proposal.id().equals(id) || proposal.positionVersion() != positionVersion) {
                throw new Failure(409, "PROPOSAL_EXPIRED", "This proposal is no longer pending.");
            }
            if (proposal.proposedBy() == player) {
                throw new Failure(403, "OPPONENT_ONLY", "Only the opponent can answer this proposal.");
            }
            proposal = null;
            // The room's seats and proposal ids are checked above; the roll itself goes
            // through the same controller and engine as every other view.
            String previousMessage = view.message;
            view.roll = null;
            controller.handle(new PlayerAction.ChaosAnswer(accept));
            if (!controller.game().isGameOver()) {
                view.message = previousMessage;   // the announcement carries this news, not the message
            }
            if (!accept) {
                announcement = "Random change declined. The position is unchanged.";
            } else if (view.roll == null) {
                announcement = "No eligible change keeps both kings safe. The position is unchanged.";
            } else {
                announcement = BoardView.describe(view.roll);
                positionVersion++;
            }
            version++;
            return snapshot(player);
        }

        private void requireVariant() {
            if (!randomChanges) throw new Failure(403, "VARIANT_DISABLED", "Random changes are disabled in this room.");
            if (blackToken == null) throw new Failure(409, "WAITING", "Wait for an opponent to join.");
            if (controller.game().status().isGameOver()) throw new Failure(409, "GAME_OVER", "The game has ended.");
        }

        private Color seat(String token) {
            if (token == null || token.isBlank()) throw new Failure(401, "AUTH_REQUIRED", "A seat token is required.");
            if (whiteToken.equals(token)) return Color.WHITE;
            if (blackToken != null && blackToken.equals(token)) return Color.BLACK;
            throw new Failure(403, "NOT_YOUR_SEAT", "This token does not own a seat in this room.");
        }

        // This also stays under the room lock: legalMoves/status temporarily mutate Board.
        private State snapshot(Color player) {
            Game game = controller.game();
            GameStatus status = game.status();
            StringBuilder board = new StringBuilder(64);
            for (int rank = 0; rank < 8; rank++) {
                for (int file = 0; file < 8; file++) {
                    Piece piece = game.board().pieceAt(new Position(file, rank));
                    board.append(piece == null ? '.' : piece.symbol());
                }
            }
            List<String> legal = blackToken != null && player == game.sideToMove() && !status.isGameOver()
                    ? game.legalMoves().stream().map(Object::toString).toList() : List.of();
            return new State(code, player, blackToken != null, version, positionVersion,
                    game.sideToMove(), status, board.toString(), legal,
                    game.history().stream().map(Move::toString).toList(),
                    view.message, randomChanges, proposal, announcement);
        }
    }

    /** No input loop and no UI resources; terminal results remain available for polling. */
    private static final class Messages implements BoardView {
        private String message = "";
        /** The last Chaos Roll, as data; the room turns it into JSON. */
        private ChaosRoll roll;
        @Override public void render(Game game) {}
        @Override public void showMessage(String message) { this.message = message; }
        @Override public void start(GameController controller) {}
        /** The browser shows its own Accept / Decline from the proposal in the JSON. */
        @Override public void askChaosConsent() {}
        @Override public void showChaosRoll(ChaosRoll roll) { this.roll = roll; }
    }
}
