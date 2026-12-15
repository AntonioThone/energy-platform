package ao.ucan.energy.consumernode.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Lê só o cabeçalho primeiro: no mesmo tópico há payloads diferentes (PROPOSED e CONFIRMED). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventHeader(String eventId, String eventType, String nodeId, long seq, long tick) { }
