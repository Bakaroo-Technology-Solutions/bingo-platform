package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GameSessionStateTest {

    @Test
    void everyStateAllowsOnlyItsDocumentedNextStates() {
        Map<GameSessionState, Set<GameSessionState>> transitions = Map.of(
                GameSessionState.DRAFT, Set.of(GameSessionState.OPEN, GameSessionState.CANCELLED),
                GameSessionState.OPEN, Set.of(GameSessionState.STARTED, GameSessionState.CANCELLED),
                GameSessionState.STARTED, Set.of(GameSessionState.DRAWING, GameSessionState.CLOSED,
                        GameSessionState.CANCELLED),
                GameSessionState.DRAWING, Set.of(GameSessionState.CLOSED),
                GameSessionState.CLOSED, Set.of(GameSessionState.SETTLED),
                GameSessionState.SETTLED, Set.of(),
                GameSessionState.CANCELLED, Set.of());

        for (GameSessionState from : GameSessionState.values()) {
            for (GameSessionState to : GameSessionState.values()) {
                assertTrue(from.canTransitionTo(to) == transitions.get(from).contains(to),
                        () -> "Unexpected transition " + from + " -> " + to);
            }
        }
    }

    @Test
    void allowsOnlyValidForwardTransitions() {
        assertTrue(GameSessionState.DRAFT.canTransitionTo(GameSessionState.OPEN));
        assertTrue(GameSessionState.OPEN.canTransitionTo(GameSessionState.STARTED));
        assertTrue(GameSessionState.STARTED.canTransitionTo(GameSessionState.DRAWING));
        assertTrue(GameSessionState.CLOSED.canTransitionTo(GameSessionState.SETTLED));
        assertTrue(GameSessionState.DRAFT.canTransitionTo(GameSessionState.CANCELLED));
        assertTrue(GameSessionState.OPEN.canTransitionTo(GameSessionState.CANCELLED));
    }

    @Test
    void rejectsBackwardsAndTerminalTransitions() {
        assertFalse(GameSessionState.SETTLED.canTransitionTo(GameSessionState.OPEN));
        assertFalse(GameSessionState.CANCELLED.canTransitionTo(GameSessionState.DRAFT));
        assertFalse(GameSessionState.OPEN.canTransitionTo(GameSessionState.DRAFT));
        assertTrue(GameSessionState.STARTED.canTransitionTo(GameSessionState.CANCELLED));
        assertFalse(GameSessionState.DRAWING.canTransitionTo(GameSessionState.CANCELLED));
        assertFalse(GameSessionState.CLOSED.canTransitionTo(GameSessionState.CANCELLED));
    }
}
