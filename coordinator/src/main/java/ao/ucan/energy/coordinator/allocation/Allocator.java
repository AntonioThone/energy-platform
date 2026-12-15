package ao.ucan.energy.coordinator.allocation;

import ao.ucan.energy.coordinator.model.CentralState;
import ao.ucan.energy.coordinator.model.NodeView;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Função pura (sem Kafka nem Spring na lógica).
 * 1) Fontes, por ordem: excedentes dos nós -> baterias dos nós (acima da reserva) -> Central (até ao limite de fornecimento).
 * 2) Prioridade entre níveis: primeiro todos os P1 da rede, depois P2, depois P3.
 * 3) Justiça dentro do mesmo nível: se a energia não chega, cada nó recebe a mesma PERCENTAGEM do seu défice
 *    (passagem proporcional), e o que sobrar completa quem ficou aquém (passagem de complemento).
 * 4) O que não é coberto fica como energia não satisfeita, por nó e por prioridade.
 * 5) O excedente que sobra carrega as baterias de outros nós (dentro do limite de carga).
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
            Map<String, Double> need = new LinkedHashMap<>();
            for (NodeView n : sorted) {
                Map<Integer, Double> dp = n.balance().deficitByPriority();
                double d = dp == null ? 0 : dp.getOrDefault(p, 0.0);
                if (d > EPS) need.put(n.nodeId(), d);
            }
            if (need.isEmpty()) continue;

            double totalNeed = need.values().stream().mapToDouble(Double::doubleValue).sum();
            double totalAvailable = sources.stream().mapToDouble(s -> s.remaining).sum();
            double ratio = Math.min(1.0, totalAvailable / totalNeed);

            Map<String, Double> left = new LinkedHashMap<>();
            for (Map.Entry<String, Double> e : need.entrySet())            // 1) passagem proporcional
                left.put(e.getKey(), e.getValue() - draw(sources, e.getKey(), e.getValue() * ratio, p, transfers));
            for (Map.Entry<String, Double> e : left.entrySet())            // 2) passagem de complemento
                e.setValue(e.getValue() - draw(sources, e.getKey(), e.getValue(), p, transfers));

            for (Map.Entry<String, Double> e : left.entrySet())
                unmet.get(e.getKey()).put(p, r(Math.max(0, e.getValue())));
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

    /** Tira até 'amount' das fontes (nunca da própria fonte do destino). Junta transferências repetidas do mesmo par. Devolve o servido. */
    private static double draw(List<Source> sources, String to, double amount, int p, List<Transfer> transfers) {
        double need = amount, served = 0;
        for (Source s : sources) {
            if (need <= EPS) break;
            if (s.remaining <= EPS || s.nodeId.equals(to)) continue;
            double x = Math.min(need, s.remaining);
            s.remaining -= x;
            need -= x;
            served += x;
            int last = transfers.size() - 1;
            Transfer prev = last >= 0 ? transfers.get(last) : null;
            if (prev != null && prev.from().equals(s.nodeId) && prev.to().equals(to)
                    && prev.kind().equals(s.kind) && prev.priority() == p) {
                transfers.set(last, new Transfer(s.nodeId, to, r(prev.kwh() + x), s.kind, p));
            } else {
                transfers.add(new Transfer(s.nodeId, to, r(x), s.kind, p));
            }
        }
        return served;
    }

    private static double r(double v) { return Math.round(v * 1000) / 1000.0; }
}
