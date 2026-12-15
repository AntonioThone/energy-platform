package ao.ucan.energy.coordinator.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Primeira leitura: só o cabeçalho, para deduplicar e escolher o tipo do payload. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventHeader(String eventId, String eventType, String nodeId, long seq, long tick) { }
