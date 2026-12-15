package ao.ucan.energy.consumernode.messaging;

/**
 * Envelope comum a todos os eventos.
 * eventId: deduplicação | seq: ordem por nó (descarta eventos atrasados) | tick: intervalo simulado.
 */
public record EventEnvelope<T>(
        String eventId,
        String eventType,
        String nodeId,
        long seq,
        long tick,
        String occurredAt,
        int schemaVersion,
        T payload) { }
