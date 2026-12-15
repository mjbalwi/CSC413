# M9 Pitch: Chaos Roll and Online Multiplayer

## Base Goal: Chaos Roll

I will add a special move called **Chaos Roll**. When both players agree to use it, the game will randomly select one non-king piece currently on the board and transform it into a different piece type.

The replacement piece will be selected using weighted probabilities based on the relative strength of each piece:

- Pawns will be the most likely result.
- Knights and bishops will have a moderate probability.
- Rooks will be less likely.
- Queens will be the least likely result.

Kings will never be selected or created by a Chaos Roll. The implementation will also prevent invalid results, such as creating a pawn on a promotion rank. The move will update the board state and continue the game normally.

This feature will require the game to handle random state changes while preserving the existing rules, board representation, and test coverage. I will add tests to verify that Chaos Roll changes pieces correctly, never modifies kings, and does not produce invalid board states.

## Stretch Goal: Online Multiplayer

*We changed the stretch goal from an AI opponent to multiplayer during M9.*

If the Chaos Roll feature is completed successfully, we will add online two-player play. One player creates a room and shares its code, and the other joins from their own browser tab. The server will be built with only the JDK (`com.sun.net.httpserver`), and both players will see the same board.

Chaos Roll will work online too: one player proposes a roll, and only the opponent can accept or decline it. The server will make sure a roll happens at most once, even if both answers arrive at the same moment.

## Success Criteria

The base goal will be complete when:

1. Both players can agree to activate Chaos Roll.
2. A valid non-king piece is randomly selected.
3. The selected piece is transformed into a different valid piece type.
4. Replacement probabilities favor weaker pieces and make queens least likely.
5. The board remains valid and the game continues normally.
6. Automated tests verify the feature and preserve all existing functionality.

The stretch goal will be complete if two players in separate browser tabs can play a full game in a shared room, and can propose, accept, and decline a Chaos Roll there.