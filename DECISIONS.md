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