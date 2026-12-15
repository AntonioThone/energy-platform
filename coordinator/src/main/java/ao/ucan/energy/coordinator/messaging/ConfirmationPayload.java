package ao.ucan.energy.coordinator.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Payload comum às duas confirmações: a dos nós (bateria) e a da Central (fornecimento).
 * Tipos "boxed": cada emissor só envia os campos que lhe dizem respeito (Jackson 3 rejeita null em primitivos).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ConfirmationPayload(Long round, String nodeId,
                                  Double batteryDischargedKwh, Double batteryChargedKwh,
                                  Double requestedKwh, Double suppliedKwh) { }
