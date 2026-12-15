package ao.ucan.energy.coordinator.allocation;

import ao.ucan.energy.coordinator.model.CentralState;
import ao.ucan.energy.coordinator.model.NodeView;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Função pura (sem Kafka nem Spring na lógica).
 * 1) Fontes, por ordem: excedentes dos nós -> baterias dos nós (acima da reserva) -> Central (até ao limite de fornecimento).
 * 2) Os défices são servidos por prioridade em TODA a rede: primeiro todos os de prioridade 1, depois 2, depois 3.
 * 3) O que não é coberto fica como energia não satisfeita, por nó e por prioridade.
 * 4) O excedente que sobra carrega as baterias de outros nós (dentro do limite de carga).
 * Ordem determinística (nós ordenados por id): o mesmo estado dá sempre a mesma alocação.
 */
@Component
public class Allocator {
    private static final double EPS = 1e-9;

    private static final class Source {
        final String nodeId; final String kind; double remaining;
        Source(String nodeId, String kind, double remaining) { this.nodeId = nodeId; this.kind = kind; this.remaining = remaining; }
    }

    public AllocationResult allocate(long round, List<NodeView> nodes, CentralState central) {
        List<NodeView> sorted = nodes.stream().sorted(Comparator.comparing(NodeView::nodeId)).toList();

        List<Source> sources = new ArrayList<>();
        for (NodeView n : sorted)
            if (n.balance().surplusKwh() > EPS) sources.add(new Source(n.nodeId(), "SURPLUS", n.balance().surplusKwh()));
        for (NodeView n : sorted)
            if (n.balance().storageAvailableKwh() > EPS) sources.add(new Source(n.nodeId(), "BATTERY", n.balance().storageAvailableKwh()));
        if (central != null && central.availableKwh() > EPS)
            sources.add(new Source("central", "CENTRAL", central.availableKwh()));

        List<Transfer> transfers = new ArrayList<>();
        Map<String, Map<Integer, Double>> unmet = new TreeMap<>();
        for (NodeView n : sorted) unmet.put(n.nodeId(), new TreeMap<>(Map.of(1, 0.0, 2, 0.0, 3, 0.0)));

        for (int p = 1; p <= 3; p++) {
            for (NodeView n : sorted) {
                double need = n.balance().deficitByPriority() == null ? 0
                        : n.balance().deficitByPriority().getOrDefault(p, 0.0);
                for (Source s : sources) {
                    if (need <= EPS) break;
                    if (s.remaining <= EPS || s.nodeId.equals(n.nodeId())) continue;
                    double x = Math.min(need, s.remaining);
                    s.remaining -= x;
                    need -= x;
                    transfers.add(new Transfer(s.nodeId, n.nodeId(), r(x), s.kind, p));
                }
                unmet.get(n.nodeId()).put(p, r(Math.max(0, need)));
            }
        }

        Map<String, Double> roomLeft = new HashMap<>();
        for (NodeView n : sorted) roomLeft.put(n.nodeId(), n.balance().storageRoomKwh());
        for (Source s : sources) {
            if (!s.kind.equals("SURPLUS")) continue;
            for (NodeView n : sorted) {
                if (s.remaining <= EPS) break;
                if (n.nodeId().equals(s.nodeId)) continue;
                double x = Math.min(s.remaining, roomLeft.get(n.nodeId()));
                if (x <= EPS) continue;
                s.remaining -= x;
                roomLeft.put(n.nodeId(), roomLeft.get(n.nodeId()) - x);
                transfers.add(new Transfer(s.nodeId, n.nodeId(), r(x), "CHARGE", 0));
            }
        }

        double totalSurplus = sorted.stream().mapToDouble(n -> n.balance().surplusKwh()).sum();
        double totalDeficit = sorted.stream().mapToDouble(n -> n.balance().deficitKwh()).sum();
        double fromCentral = transfers.stream().filter(t -> t.kind().equals("CENTRAL")).mapToDouble(Transfer::kwh).sum();
        double unmetTotal = unmet.values().stream().flatMap(m -> m.values().stream()).mapToDouble(Double::doubleValue).sum();

        return new AllocationResult(round, List.copyOf(transfers), unmet,
                r(totalSurplus), r(totalDeficit), r(fromCentral), r(unmetTotal));
    }

    private static double r(double v) { return Math.round(v * 1000) / 1000.0; }
}
