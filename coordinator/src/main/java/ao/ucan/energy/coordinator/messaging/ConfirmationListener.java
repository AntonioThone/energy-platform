package ao.ucan.energy.coordinator.messaging;

import ao.ucan.energy.coordinator.allocation.ConfirmationTracker;
import ao.ucan.energy.coordinator.state.NetworkState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Consumer group próprio: lê energy.allocations e trata só as confirmações (as propostas são do próprio Coordinator). */
@Slf4j
@Component
public class ConfirmationListener {
    private final ObjectMapper json;
    private final NetworkState state;
    private final ConfirmationTracker tracker;

    public ConfirmationListener(ObjectMapper json, NetworkState state, ConfirmationTracker tracker) {
        this.json = json;
        this.state = state;
        this.tracker = tracker;
    }

    @KafkaListener(topics = "energy.allocations", groupId = "coordinator-confirmations")
    public void onMessage(String message) {
        try {
            EventHeader h = json.readValue(message, EventHeader.class);
            if (!"ENERGY_ALLOCATION_CONFIRMED".equals(h.eventType())) return;
            if (h.eventId() == null || state.isDuplicate(h.eventId())) return;
            tracker.confirm(json.readValue(message, ConfirmationEvent.class).payload());
        } catch (Exception e) {
            log.warn("Confirmação inválida descartada: {}", e.getMessage());
        }
    }
}
