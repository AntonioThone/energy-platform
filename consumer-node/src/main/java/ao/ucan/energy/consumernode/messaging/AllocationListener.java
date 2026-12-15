package ao.ucan.energy.consumernode.messaging;

import ao.ucan.energy.consumernode.engine.NodeEngine;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Cada nó tem o seu consumer group (node-<id>) e filtra as propostas dirigidas a si.
 * Aplica a parte que lhe toca (descarregar ou carregar a bateria) e publica ENERGY_ALLOCATION_CONFIRMED com o valor realmente aplicado.
 */
@Slf4j
@Component
public class AllocationListener {
    private final ObjectMapper json;
    private final NodeEngine engine;
    private final SnapshotPublisher publisher;
    private final String nodeId;
    private final Set<String> seen = Collections.newSetFromMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 1000; }
    });

    public AllocationListener(ObjectMapper json, NodeEngine engine, SnapshotPublisher publisher,
                              @Value("${node.id}") String nodeId) {
        this.json = json;
        this.engine = engine;
        this.publisher = publisher;
        this.nodeId = nodeId;
    }

    @KafkaListener(topics = "energy.allocations", groupId = "node-${node.id}")
    public void onMessage(String message) {
        try {
            EventHeader h = json.readValue(message, EventHeader.class);
            if (!"ENERGY_ALLOCATION_PROPOSED".equals(h.eventType())) return;
            if (!seen.add(h.eventId())) { log.info("Proposta duplicada ignorada: {}", h.eventId()); return; }

            NodeAllocation a = json.readValue(message, AllocationEvent.class).payload();
            if (a == null || !nodeId.equals(a.nodeId())) return;

            double[] done = engine.applyAllocation(a);
            publisher.send("energy.allocations", "ENERGY_ALLOCATION_CONFIRMED", engine.currentTick(),
                    new AllocationConfirmation(a.round(), nodeId, a.receivedKwh(), done[0], done[1], a.unmetByPriority()));
        } catch (Exception e) {
            log.warn("Alocação inválida descartada: {}", e.getMessage());
        }
    }
}
