package ao.ucan.energy.coordinator.allocation;

import java.util.List;
import java.util.Map;

/** Proposta enviada a cada participante (key = nodeId em energy.allocations). */
public record NodeAllocation(long round, String nodeId, double receivedKwh, double sentKwh,
                             double batteryDischargeKwh, double batteryChargeKwh,
                             Map<Integer, Double> unmetByPriority, List<Transfer> transfers) {

    public static NodeAllocation of(AllocationResult r, String nodeId) {
        List<Transfer> mine = r.transfers().stream()
                .filter(t -> t.from().equals(nodeId) || t.to().equals(nodeId)).toList();
        double received = mine.stream().filter(t -> t.to().equals(nodeId)).mapToDouble(Transfer::kwh).sum();
        double sent = mine.stream().filter(t -> t.from().equals(nodeId)).mapToDouble(Transfer::kwh).sum();
        double discharge = mine.stream().filter(t -> t.from().equals(nodeId) && !t.kind().equals("SURPLUS"))
                .mapToDouble(Transfer::kwh).sum();
        double charge = mine.stream().filter(t -> t.to().equals(nodeId) && t.kind().equals("CHARGE"))
                .mapToDouble(Transfer::kwh).sum();
        return new NodeAllocation(r.round(), nodeId, r3(received), r3(sent), r3(discharge), r3(charge),
                r.unmetByNode().getOrDefault(nodeId, Map.of()), mine);
    }

    private static double r3(double v) { return Math.round(v * 1000) / 1000.0; }
}
