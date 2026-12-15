package ao.ucan.energy.consumernode.messaging;

import ao.ucan.energy.consumernode.balance.NodeBalance;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Publica o estado completo do nó (event-carried state transfer) em energy.node.events, com chave = nodeId.
 * Mesma chave -> mesma partição -> ordem garantida por nó.
 * seq começa no relógio do arranque: continua a crescer depois de um reinício do nó.
 */
@Slf4j
@Component
public class SnapshotPublisher {
    public static final String TOPIC = "energy.node.events";

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final String nodeId;
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis());

    public SnapshotPublisher(KafkaTemplate<String, String> kafka, ObjectMapper json,
                             @Value("${node.id}") String nodeId) {
        this.kafka = kafka;
        this.json = json;
        this.nodeId = nodeId;
    }

    public void publish(long tick, String eventType, NodeBalance balance) {
        var env = new EventEnvelope<>(UUID.randomUUID().toString(), eventType, nodeId,
                seq.incrementAndGet(), tick, Instant.now().toString(), 1, balance);
        try {
            kafka.send(TOPIC, nodeId, json.writeValueAsString(env))
                 .whenComplete((res, ex) -> {
                     if (ex != null) log.warn("Falha a publicar {} (seq={}): {}", eventType, env.seq(), ex.getMessage());
                 });
        } catch (Exception e) {
            // O nó continua autónomo mesmo sem Kafka: o snapshot seguinte volta a levar o estado completo.
            log.warn("Kafka indisponível, snapshot {} não enviado: {}", env.seq(), e.getMessage());
        }
    }
}
