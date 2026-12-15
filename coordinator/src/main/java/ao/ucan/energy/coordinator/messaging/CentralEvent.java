package ao.ucan.energy.coordinator.messaging;

import ao.ucan.energy.coordinator.model.CentralState;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CentralEvent(String eventId, String eventType, String nodeId, long seq, long tick,
                           String occurredAt, int schemaVersion, CentralState payload) { }
