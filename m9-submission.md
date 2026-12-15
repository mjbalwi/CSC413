# M9 Submission

## 1. Group

Majeed Balwi | mjbalwi | Came up with Chaos Roll. Refactored Youcef's first version so it follows MVC: moved the rules into the engine (`ChaosRoll`, `Game.replacePiece`), the consent step into `GameController`, and added it to the other views.

Youcef Ramzi Toumi | youcef1512 | Came up with online play. Implemented the first version of both online play (`OnlineServer`, `RoomService`, the browser client) and Chaos Roll, used Vercel for hosting and deploying and render for free server.

## 2. What we built

**Base goal: Chaos Roll.**
- One player asks for a Chaos Roll, and the other player accepts or declines.
- On accept, the engine picks a random non-king piece and turns it into a random different type of the same colour.
- A roll is never allowed to:
  - touch a king or create one,
  - put a pawn on rank 1 or 8,
  - leave either king in check.
- If a corner rook changes, its castling right is removed. If the pawn that can be taken en passant changes, en passant is removed.
- Ignoring a request and making a move counts as declining it.

**Stretch goal: online multiplayer, reached.** We changed the stretch goal from an AI opponent to online multiplayer during M9. Two players play from separate browser tabs, using a JDK-only server (`com.sun.net.httpserver`):
- One player creates a room and shares its code, and the other joins. The creator plays White.
- The server checks every move with the same `GameController` and engine as the other views. It rejects moves made out of turn and illegal moves.
- Both browsers refresh every 750 ms, so the players see the same board and move history.
- In a room with random changes turned on, either player can propose a Chaos Roll, and only the opponent can accept it.

### How to run

```bash
./mvnw -q compile
```

Same computer, in a window: click **Chaos Roll**, then the opponent clicks **Accept** or **Decline**. The changed square turns purple.
```bash
java -cp target/classes edu.sfsu.csc413.chess.Main swing
```

Same computer, in a terminal: type `chaos`, then the opponent types `accept` or `decline`.
```bash
java -cp target/classes edu.sfsu.csc413.chess.Main ansi
java -cp target/classes edu.sfsu.csc413.chess.Main console
```

In the browser:
```bash
java -cp target/classes edu.sfsu.csc413.chess.Main online        # optional port: ... online 9000
```
1. Open `http://localhost:8080` and create a room. Turn on random changes if you want Chaos Roll.
2. Open a second tab, go to the same address, and join with the room code.
3. Play by clicking a piece and then its destination. In a random-changes room, one player can propose a Chaos Roll and the other accepts or declines.

## 3. The check

Run `./mvnw test`. There are **329 tests, 0 failures**.

- `src/test/java/edu/sfsu/csc413/chess/engine/ChaosRollTest.java` checks the engine. Rolls are random, so most tests check rules that must hold on every roll, repeated 30–50 times each:
  - exactly one square changes,
  - no king is touched or created,
  - no pawn lands on rank 1 or 8,
  - neither king is left in check.

  It also has exact tests that call `replacePiece` directly:
  - a changed a1 rook loses only queenside castling,
  - castling rights already lost stay lost,
  - a changed en passant pawn removes en passant, and a change elsewhere keeps it,
  - a roll may leave stalemate,
  - undo stops at a roll,
  - kings are refused.
- `src/test/java/edu/sfsu/csc413/chess/view/ChaosControllerTest.java` checks the controller flow:
  - request then accept rolls once,
  - decline leaves the board alone,
  - answering with nothing pending is refused,
  - a real move cancels the request, but an illegal move attempt does not,
  - an undo that happens cancels the request, but a refused undo does not.
- `src/test/java/edu/sfsu/csc413/chess/view/online/RandomChangeTest.java` and `RoomServiceTest.java` check the online rules:
  - only the opponent can accept,
  - two simultaneous accepts roll only once,
  - an old answer cannot resolve a newer proposal,
  - move history survives a roll.
- `PerftTest` (from M8) still passes, which shows standard chess rules did not change.

## 4. What doesn't work

- **Undo cannot go back past the last Chaos Roll.** A roll is not a move, so it is not in `history()`. Undo stops at the roll and says "Nothing to undo." (`Game.java:276`).
- **Browser play only works on the same computer.** The server listens on `127.0.0.1` by default (`OnlineServer.java:49`), so a second computer cannot connect. Setting `CHESS_BIND=0.0.0.0` might allow play on a local network, but we never tested it.
- **Online rooms live only in memory.** Restarting the server loses every game.
- **Undo is not available in browser games.** It works only in the same-computer views.
- **The roll is not weighted.** The pitch promised pawns most likely and queens least likely (success criterion 4). The current roll picks a piece with equal odds, then a type with equal odds (`ChaosRoll.java:48`).
- **Same-computer play cannot tell players apart.** Anyone at the keyboard can type `accept`, including the player who asked for the roll. Browser play does check this with seat tokens.
- **`ConsoleView` and `EmojiView` prompts don't list `chaos`.** The command still works in them, but those files are frozen by `AGENTS.md`, so their prompts weren't updated.
- **One MVC leak remains online.** `RoomService.move` finds out whether a move was illegal by reading the error text back from its view (`RoomService.java:160-170`).
---

## Majeed Balwi

### 5. Tools

Claude Code (CLI) with **Claude Opus 5.5** (`claude-opus-5-5`).

### 6. What it broke

**Problem 1: the first version broke MVC.** In the first version (Youcef's PR, commit `39443e5`), Chaos Roll lived in `view/online/RandomChangeController.java`, a file that has since been deleted:
- **Assumption challenged:** that a new game feature could live in a view. Chaos Roll changes the game's rules, but the view package worked them out: castling rights in `castlingRightOf` (line 101), en passant in `replacementAt` (line 79), and it swapped in a whole new `Game` (line 53), which wiped the move history.
- Because it lived in the online view, Chaos Roll only worked online. No other view could reuse it.
- It returned a finished sentence for the view to print, instead of data the view could decide how to show.

I refactored it:
- The rules moved into the model: `engine/ChaosRoll.java` and `Game.replacePiece` at `Game.java:261`.
- The consent step moved into the controller: `GameController.java:105-124`.
- The wording moved into the view: `BoardView.java:89-103`.
- `RandomChangeController.java` was deleted, and the online room now uses the normal `GameController` (`RoomService.java:135`).

**Problem 2: undo created a loophole.** Once the roll changed the same `Game` in place, undo broke it:
- **Assumption challenged:** that undo only ever has to reverse moves. A roll changes the board without being a move.
- `Board.undo` (`Board.java:61`) puts back the exact piece saved in each `Move`.
- So undoing a move made before a roll turned the changed piece back into its old type.
- Example: play `g1f3`, then the knight becomes a bishop, then undo `g1f3`. The knight is back and the roll is quietly erased.

I fixed it so undo can't go back past the latest roll. `Game` records `undoFloor` when a roll happens (`Game.java:43`, `:272`), and `undoLastMove` stops there (`Game.java:277`).

### 7. Requests

My requests to Claude Code, word for word, and what came back:

- *"lets work together to fix the major breaks bc i want to learn along the way. So for random change the feature is chaos roll where random piece on board is changed to a random piece. this should 100% go in model. how do i break aprt this problem? like how should i decide how many classes this will be?"*
  It came back with a breakdown of the jobs:
  - which changes are allowed and how to apply one: the **model**,
  - when a roll may happen: the **controller**,
  - the announcement wording: the **view**.
  It also pointed out that `AGENTS.md` forbade editing `engine/`, so I added an M9 section that allows it.
- *"chaos roll should be its own class for single responsibility and openclosed. better for maintainability. what do you think"*
  It agreed, but said Open/Closed only holds if `Game` first gets one general method that keeps castling and en passant correct. That became `replacePiece`. It also advised against a `Variant` interface until there's a second variant.
- *"does the model return what the view is supposed to show?"*
  The answer was no: the model returns data, a `ChaosRoll(square, before, after)` record, and each view decides how to show it. That was also the problem with the first version, which returned a sentence instead of data.
- The flow I wanted was: one player proposes, and the other accepts (the roll happens), declines, or ignores it. *"user can just ignore it and continue playing. undo can still run. or would it be easier to force an answer"*
  It said ignoring is easier as long as a move or undo that actually happens cancels the request. Forcing an answer would mean locking the board in every view. That rule is now `GameController.java:93` and `:102`.

### 8. Review

1. **`Game.replacePiece` and the undo floor, `Game.java:261-278`.**
   - *What it does:* changes one piece, clears that corner's castling right and the en passant square if needed, and stops undo from going back past the roll.
   - *How I checked it:* `ChaosRollTest.undoStopsAtTheRoll` (`ChaosRollTest.java:139`) plays `g1f3`, turns the knight into a bishop, and asserts that undo is refused and the bishop stays. The castling and en passant tests check the bookkeeping.
   - *Decision:* kept. It is package-private, so only the engine can call it and views can't.
2. **The pending-roll state in `GameController`, `GameController.java:35` and `:84-124`.**
   - *What it does:* remembers that a request is waiting. Accept or decline answers it, and a move or undo that actually happens cancels it.
   - *How I checked it:* `ChaosControllerTest.moveCancelsRequest` (`:100`) and `illegalMoveKeepsRequest` (`:109`), plus a scripted console game: `chaos`, `e2e4`, `accept` gives "No Chaos Roll is waiting for an answer."
   - *Decision:* kept. An illegal move attempt does not cancel the request, so a typo doesn't throw it away.

---

## Youcef Ramzi Toumi

### 5. Tools:
Used Claude code Opus 5.5, codex in intellij with student access, Chat gpt to guide me through and explain while I do the thinking and logic.

### 6. What it broke,
1. One game one local player loop.
   - The engine was built for one game played locally, making it take two players, made a kaos, hard to fix, and I had to modify a lot of functions minimally:
   - GameController.runLoop() (GameContoller.java:64) expects the next move in a single view.
   (BoardView.nextAction, BoardView.java:60).
  - Online game can have multiple sessions at once, and two views for two opponents.
      - So that each Game gets it's own session without mixing.
      - User experience can be challenging also if someone wants to save their Advanecement in the game.
2. Whoever is at the keyboard owns the game
    - Locally one person at the screen is the right player.
    - online we need to implement (RoomService.java:113).
    - A token that doesn't own a seat is rejected with NOT_YOUR_SEAT(231)
    - A move out of turn is rejected with WRONG_TURN (155).
   
3- The view decides when a move is wrong. 
    - Locally a the controller reports an illegal move by calling showMessage on the view, but online the server needs a boolean andwer via HTTP. RoomService passes the move to the real controller (controller.handle(new PlayerAction.Move(...)), line 165)
    -(RoomService.java:255) collets the controller's message so it's sent to the browser.
Changes: 
Existing code: only Main.java, lines 10 and 23–24, which add the online option.
New: view/online/RoomService.java, OnlineServer.java and OnlineJson.java, plus the browser page in src/main/resources/online/.
Not changed: anything in model/, engine/ or factory/, and GameController. Majeed's refactor did change Game and GameController, but that's his part.

### 7. Requests
The M9 online request (the long one, "Extend my existing Java chess engine into an online multiplayer game…").
What came back: baseline 83 tests green, no perft test in the M7 checkout. Then a design with one JDK HTTP server, one Game and GameController per room, secret seat tokens, a lock per room, and browser polling. Vercel can host only the page; the Java server has to run elsewhere.
The Chaos Roll consent request ("Update the base goal with a mutually approved random-piece transformation…").
What came back: 4 rule questions, and the answers you chose:
either player's non-king piece can change,
no pawn on rank 1 or 8,
both kings stay out of check,
the turn isn't used up.
Then the tests: 115 in total, including the original 83.
Codex for requests 1 and 2 and Claude Code for request 3.
### 8. Review
**Place A: RoomService.java:150 (move)
**
What it does: before a move reaches the engine, checks that:
the token owns a seat,
the opponent has joined,
the game isn't over,
it's that player's turn (155),
the move was made against the current position (157).

Then it passes the move to the real controller (165). If the game's history didn't grow, it returns ILLEGAL_MOVE (169).

How it was checked:
RoomServiceTest: illegalMoveLeavesTheEntirePositionUnchanged (38), blackCannotMoveFirstAndWhiteCannotMoveTwice (49), requestsMustOwnASeatInThatSpecificRoom (59), staleRequestsCannotApplyToANewerPosition (77), simultaneousMovesFromBothSeatsApplyOnlyTheSideToMove (112).
OnlineServerTest.httpRejectsIllegalMovesWrongTurnsAndOtherRoomsTokens (49).
Live in the browser: an illegal move was rejected, and the waiting player's board was locked.

**Place B: RoomService.java:139–235 (the synchronized room methods and snapshot)
**
What it does: one lock per room covers every move and every board read. Reading has to be locked too, because legalMoves() and status() move pieces on the board temporarily (MoveGenerator.java:45 and 49). The comment at line 234 says this.
How it was checked:
RoomServiceTest: simultaneousMovesFromOneSeatApplyOnlyOnce (96), simultaneousMovesFromBothSeatsApplyOnlyTheSideToMove (112).
OnlineServerTest: simultaneousJoinClaimsOnlyOneBlackSeat (109), simultaneousHttpMovesApplyOnlyOnce (118), simultaneousHttpAcceptanceTransformsOnlyOnce (128).
The race tests were repeated 5 times with no failures.
