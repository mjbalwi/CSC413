    # M8 Submission

## Group

I completed this milestone individually.

## Tools

I used Java, Maven, JUnit, Git, Claude Code, and Claude Opus 5.5. I used perft tests to compare the engine's move counts against expected published counts.

## The Gap

The engine needed to support chess rules that depend on game history rather than only the current board.

Only `Game.java` was changed for the implementation. I also added three new files for the tests and documentation.

The missing state included:

- Castling rights
- The en passant target square
- Correct handling of special moves during apply and undo operations

## Requests

I asked for help implementing and testing castling, en passant, FEN position loading, and perft validation while preserving the existing move representation and test suite.

## The First Red

I did not commit a failing test before implementing the changes. When I first ran the complete test suite, all 11 tests passed.

This means the implementation was validated by the existing tests and the new perft tests on the first run rather than by a committed red-green test sequence.

## A Bug Perft Found

I deliberately removed the check that prevents the king from crossing an attacked square during kingside castling.

The removed check allowed the king to pass through `f1` or `f8` even when that square was attacked.

The Kiwipete perft results with this bug were:

| Depth | Expected | With Bug | Difference |
|---|---:|---:|---:|
| 1 | 48 | 48 | None |
| 2 | 2,039 | 2,041 | 2 extra |
| 3 | 97,862 | 98,069 | 207 extra |

Perft did not detect the bug at depth 1, but it detected the incorrect additional moves at depths 2 and 3. I reverted the deliberate change, and `Game.java` now matches the committed implementation.

## Review

I represented castling rights as a four-bit integer called `castlingRights` in `Game.java`. I kept this design because castling rights belong to the game position and can be saved and restored as one piece of state.

I updated castling rights whenever a move starts or ends on `e1`, `h1`, `a1`, `e8`, `h8`, or `a8`. This also removes a castling right when a rook is captured on its original square.

I represented en passant state with `enPassantSquare`. I set it after a pawn moves two squares and cleared it after any other move.

I kept the existing `Move` representation. Castling remains the king's two-square move, while the rook is moved separately when applying and undoing the move.

I represented en passant as a capture onto an empty square. The captured pawn is removed from the mover's rank.

I used the `Saved` stack to restore castling rights, the en passant square, and the en passant state during undo operations.

`PerftTest` also checks that the board is unchanged after perft completes.

## Comparison

I compared the correct implementation against the deliberate-bug run.

At depth 1, both versions produced 48 moves, so a shallow test was insufficient to detect the missing attacked-square check. At depth 2, the buggy version produced 2 extra moves. At depth 3, the difference increased to 207 extra moves.

This comparison showed that deeper perft testing is necessary because an illegal special move may not immediately affect the first move count but can create many additional incorrect positions at later depths.