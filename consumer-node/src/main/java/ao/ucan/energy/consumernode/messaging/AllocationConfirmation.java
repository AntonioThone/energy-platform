package ao.ucan.energy.consumernode.messaging;

import java.util.Map;

/** O que o nó aplicou de facto (pode ser menos do que o proposto, se a bateria mudou entretanto). */
public record AllocationConfirmation(long round, String nodeId, double receivedKwh,
                                     double batteryDischargedKwh, double batteryChargedKwh,
                                     Map<Integer, Double> unmetByPriority) { }
