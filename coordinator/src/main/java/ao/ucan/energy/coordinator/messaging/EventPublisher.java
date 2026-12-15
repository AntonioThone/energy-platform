package ao.ucan.energy.coordinator.messaging;

import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

@Slf4j
@Component
public class EventPublisher {
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis());

    public EventPublisher(KafkaTemplate<String, String> kafka, ObjectMapper json) {
        this.kafka = kafka;
        this.json = json;
    }

    public void publish(String topic, String key, String eventType, long round, Object payload) {
        var env = new EventEnvelope<>(UUID.randomUUID().toString(), eventType, "coordinator",
                seq.incrementAndGet(), round, Instant.now().toString(), 1, payload);
        try {
            kafka.send(topic, key, json.writeValueAsString(env)).whenComplete((r, ex) -> {
                if (ex != null) log.warn("Falha a publicar {} para {}: {}", eventType, key, ex.getMessage());
            });
        } catch (Exception e) {
            log.warn("Kafka indisponível, {} não enviado: {}", eventType, e.getMessage());
        }
    }
}
