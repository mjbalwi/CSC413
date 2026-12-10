# M9 Pitch: Chaos Roll and AI Opponent

## Base Goal: Chaos Roll

I will add a special move called **Chaos Roll**. When both players agree to use it, the game will randomly select one non-king piece currently on the board and transform it into a different piece type.

The replacement piece will be selected using weighted probabilities based on the relative strength of each piece:

- Pawns will be the most likely result.
- Knights and bishops will have a moderate probability.
- Rooks will be less likely.
- Queens will be the least likely result.

Kings will never be selected or created by a Chaos Roll. The implementation will also prevent invalid results, such as creating a pawn on a promotion rank. The move will update the board state and continue the game normally.

This feature will require the game to handle random state changes while preserving the existing rules, board representation, and test coverage. I will add tests to verify that Chaos Roll changes pieces correctly, never modifies kings, and does not produce invalid board states.

## Stretch Goal: AI Opponent

If the Chaos Roll feature is completed successfully, I will add an AI opponent as a stretch goal. The AI will generate legal moves and choose moves based on a basic board evaluation. The evaluation may consider material value, giving higher values to queens and rooks than to bishops, knights, and pawns.

The AI will be designed to work with the existing game engine and move-generation system. If time permits, it will also account for Chaos Roll decisions when evaluating possible moves.

## Success Criteria

The base goal will be complete when:

1. Both players can agree to activate Chaos Roll.
2. A valid non-king piece is randomly selected.
3. The selected piece is transformed into a different valid piece type.
4. Replacement probabilities favor weaker pieces and make queens least likely.
5. The board remains valid and the game continues normally.
6. Automated tests verify the feature and preserve all existing functionality.

The stretch goal will be complete if the game includes an opponent that can generate legal moves and select a reasonable move using board evaluation.