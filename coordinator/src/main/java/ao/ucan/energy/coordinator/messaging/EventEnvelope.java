package ao.ucan.energy.coordinator.messaging;

public record EventEnvelope<T>(String eventId, String eventType, String nodeId, long seq, long tick,
                               String occurredAt, int schemaVersion, T payload) { }
