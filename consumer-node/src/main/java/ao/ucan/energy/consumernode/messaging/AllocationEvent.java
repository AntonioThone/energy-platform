package ao.ucan.energy.consumernode.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AllocationEvent(String eventId, String eventType, String nodeId, long seq, long tick,
                              String occurredAt, int schemaVersion, NodeAllocation payload) { }
