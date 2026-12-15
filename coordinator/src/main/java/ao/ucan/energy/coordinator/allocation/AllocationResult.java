package ao.ucan.energy.coordinator.allocation;

import java.util.List;
import java.util.Map;

public record AllocationResult(long round, List<Transfer> transfers,
                               Map<String, Map<Integer, Double>> unmetByNode,
                               double totalSurplusKwh, double totalDeficitKwh,
                               double fromCentralKwh, double unmetKwh) { }
