# Decisions

## 1. Castling Rights

Castling rights are stored as an integer with four bits in `Game.java` through `castlingRights`. The alternative was storing booleans in the `King` and `Rook` classes.

`updateRights` clears the appropriate bits whenever a move's from-square or to-square is `e1`, `h1`, `a1`, `e8`, `h8`, or `a8`. This means that capturing a rook on its original square also removes that castling right.

The Kiwipete position at depth 2 or deeper would detect an incorrect implementation.

## 2. En Passant

The en passant target square is stored in `Game.java` as `enPassantSquare`. It is set in `play()` after a pawn moves two squares and is cleared after any other move.

The alternative was determining en passant eligibility by examining the last move in `history()`.

Positions 3 at depths 3 and 4 would detect an incorrect implementation.

## 3. Move Representation

The `Move` representation remains unchanged.

- A castling move is represented as the king moving two squares.
- The corresponding rook is moved in `applyToBoard()` and restored in `undoOnBoard()`.
- An en passant move is represented as a capture onto an empty square.
- The captured pawn is removed from the mover's rank.
- Undo operations use the `Saved` stack to restore castling rights, the en passant square, and the en passant flag.

`PerftTest` verifies that the board is unchanged after running `perft`.



## 4. Where Chaos Roll Lives

*Author: Majeed Balwi*

**Context.** In the first version, Chaos Roll lived in `view/online/RandomChangeController.java`. The view package worked out castling and en passant rules itself. It also built a whole new `Game` for each roll, which wiped the move history, and it returned a finished sentence. So Chaos Roll only worked online, and the view was doing the model's job.

**Options.**
- Keep it in the online controller.
- Add a `chaosRoll()` method directly to `Game`.
- Make a separate engine class, `ChaosRoll`, and add one general method to `Game` that it calls.

**Decision.** A separate class, `engine/ChaosRoll.java`. It is a record of what changed (square, old piece, new type) with a static `roll(Game)` that picks a safe change.
- `Game` gets one general method, `replacePiece`, which is package-private so views can't call it. It is the only code that touches the private castling rights and en passant square, so they always stay in step with the board.
- The controller decides when a roll happens, after the opponent agrees.
- The views turn the record into text, a highlighted square, or JSON.

`Game` keeps the standard rules, and the variant stays in its own class.

**How we'd know it's wrong.**
- A second variant (for example, random promotions) can't be written without editing `Game` again. That would mean `replacePiece` isn't general enough.
- After a roll, `legalMoves()` offers castling with a piece that is no longer a rook.
- `ChaosRollTest`'s repeated checks fail: more than one square changed, a king was touched, or a king was left in check.

## 5. Undo and Chaos Roll

*Author: Majeed Balwi*

**Context.** A roll changes the board in place, but it is not a move. `Board.undo` puts back the exact piece saved in each `Move`. So undoing a move made before a roll quietly reversed part of the roll. For example: play `g1f3`, the knight becomes a bishop, then undo `g1f3`, and the knight is back.

**Options.**
- Stop undo at the latest roll.
- Make rolls undoable by putting them on the undo stack.
- Leave it as it is.

**Decision.** Stop undo at the latest roll. `Game` records the history size when a roll happens (`undoFloor`), and `undoLastMove` won't go below it, so the player sees "Nothing to undo." It takes three lines, never leaves the board half-reverted, and matches the choice that a roll is not a move.

**How we'd know it's wrong.**
- Undo ever turns a rolled piece back into its old type. `ChaosRollTest.undoStopsAtTheRoll` checks this.
- Players regularly want to take back a roll they accepted. That would point to making rolls undoable instead.

## 6. 

*Author: Youcef Ramzi Toumi*

**Context.**
Two players can send request over HTTP and the server handles them, (OnlineServer.java: 38-39) so tow request can arrice at the same time.
Game and Board are not safe for two threads.
Without protection a double click could play a move twice. 


**Options.**
We can implement one global lock for the whole server.
or One lock per room which is more convenient: 
  so it's synchronized(RoomService.java:139, 146, 150,178,191),
    - this way rooms don't lock each other. 
    - moves in the room happen respectively in order.


**Decision.**
Option 2 was implement local to each room. 
Board reads are inside the lock on purpose RoomService.java:234


**How we'd know it's wrong.**
A move appears twice in the history, or the two players see different boards.
With many rooms, players wait noticeably long. That would mean the lock is held too long, and reads may need a different approach.
A race test fails:
RoomServiceTest: simultaneousMovesFromOneSeatApplyOnlyOnce (96), simultaneousMovesFromBothSeatsApplyOnlyTheSideToMove (112).
OnlineServerTest: simultaneousJoinClaimsOnlyOneBlackSeat (109), simultaneousHttpMovesApplyOnlyOnce (118), simultaneousHttpAcceptanceTransformsOnlyOnce (128).
