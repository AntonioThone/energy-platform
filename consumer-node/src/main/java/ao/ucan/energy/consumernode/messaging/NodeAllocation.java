package ao.ucan.energy.consumernode.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NodeAllocation(long round, String nodeId, double receivedKwh, double sentKwh,
                             double batteryDischargeKwh, double batteryChargeKwh,
                             Map<Integer, Double> unmetByPriority, List<Transfer> transfers) { }
