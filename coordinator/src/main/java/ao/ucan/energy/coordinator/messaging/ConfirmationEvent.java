package ao.ucan.energy.coordinator.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ConfirmationEvent(String eventId, String eventType, String nodeId, Long seq, Long tick,
                                ConfirmationPayload payload) { }
