package ao.ucan.energy.coordinator.messaging;

import ao.ucan.energy.coordinator.state.NetworkState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Consumo concorrente: 3 threads, uma por partição. Como a chave é o nodeId, os eventos de um nó chegam sempre pela mesma thread e na ordem.
 * O offset só é confirmado depois de processar (ack-mode=record): at-least-once.
 * Os duplicados resultantes são eliminados pelo eventId.
 */
@Slf4j
@Component
public class NodeEventListener {
    private final ObjectMapper json;
    private final NetworkState state;

    public NodeEventListener(ObjectMapper json, NetworkState state) {
        this.json = json;
        this.state = state;
    }

    @KafkaListener(topics = "energy.node.events", groupId = "coordinator", concurrency = "3")
    public void onMessage(String message) {
        try {
            EventHeader h = json.readValue(message, EventHeader.class);
            if (h.eventId() == null || h.nodeId() == null) {
                state.countInvalid();
                log.warn("Evento sem eventId/nodeId descartado");
                return;
            }
            if (state.isDuplicate(h.eventId())) {
                log.info("Duplicado ignorado: {} ({})", h.eventId(), h.nodeId());
                return;
            }
            if ("central".equals(h.nodeId())) state.applyCentral(json.readValue(message, CentralEvent.class));
            else state.applyNode(json.readValue(message, NodeEvent.class));
        } catch (Exception e) {
            state.countInvalid();
            log.warn("Mensagem inválida descartada: {}", e.getMessage());
        }
    }
}
