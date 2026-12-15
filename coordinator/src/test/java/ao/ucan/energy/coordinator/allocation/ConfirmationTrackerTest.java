package ao.ucan.energy.coordinator.allocation;

import ao.ucan.energy.coordinator.messaging.ConfirmationPayload;
import ao.ucan.energy.coordinator.state.OperationLog;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ConfirmationTrackerTest {

    private static NodeAllocation proposal(String id, double discharge) {
        return new NodeAllocation(1, id, 0, discharge, discharge, 0, Map.of(), List.of());
    }

    @Test
    void divergenciaRepetidaEFaltaDeConfirmacaoSaoTratadas() {
        var tracker = new ConfirmationTracker(new OperationLog());
        tracker.register(1, Map.of("node-a", proposal("node-a", 0.5), "node-b", proposal("node-b", 0.0)));

        tracker.confirm(new ConfirmationPayload(1L, "node-a", 0.2, 0.0, null, null));  // aplicou 0,2 de 0,5
        tracker.confirm(new ConfirmationPayload(1L, "node-a", 0.2, 0.0, null, null));  // repetida: ignorada
        tracker.register(4, Map.of());                                                 // fecha a ronda 1: node-b não confirmou

        var s = tracker.stats();
        assertEquals(1, s.confirmed());
        assertEquals(1, s.divergences());
        assertEquals(1, s.missing());
        assertEquals("ronda 1: 1/2 confirmadas", s.lastRound());
    }
}
