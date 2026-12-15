package ao.ucan.energy.coordinator.messaging;

import ao.ucan.energy.coordinator.model.NodeBalance;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NodeEvent(String eventId, String eventType, String nodeId, long seq, long tick,
                        String occurredAt, int schemaVersion, NodeBalance payload) { }
