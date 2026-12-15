package ao.ucan.energy.coordinator.engine;

import ao.ucan.energy.coordinator.allocation.AllocationResult;
import ao.ucan.energy.coordinator.allocation.Allocator;
import ao.ucan.energy.coordinator.allocation.NodeAllocation;
import ao.ucan.energy.coordinator.messaging.EventPublisher;
import ao.ucan.energy.coordinator.model.NodeView;
import ao.ucan.energy.coordinator.state.NetworkState;
import ao.ucan.energy.coordinator.state.OperationLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ronda de coordenação (uma só thread): detecção de indisponibilidade, depois alocação sobre um snapshot do estado.
 * A ingestão é concorrente; a decisão é serializada, por isso não há condições de corrida na alocação.
 */
@Service
public class CoordinatorEngine {
    private final NetworkState state;
    private final Allocator allocator;
    private final EventPublisher publisher;
    private final OperationLog oplog;
    private final long timeoutMs;
    private final long removeAfterMs;
    private final AtomicLong round = new AtomicLong();
    private volatile AllocationResult last;

    public CoordinatorEngine(NetworkState state, Allocator allocator, EventPublisher publisher, OperationLog oplog,
                             @Value("${coordinator.node-timeout-ms:15000}") long timeoutMs,
                             @Value("${coordinator.node-remove-ms:120000}") long removeAfterMs) {
        this.state = state;
        this.allocator = allocator;
        this.publisher = publisher;
        this.oplog = oplog;
        this.timeoutMs = timeoutMs;
        this.removeAfterMs = removeAfterMs;
    }

    @Scheduled(fixedRateString = "${coordinator.round-ms:5000}", initialDelayString = "${coordinator.round-ms:5000}")
    public void runRound() {
        long now = System.currentTimeMillis();

        for (String id : state.markStaleOffline(now, timeoutMs)) {
            oplog.add("Nó " + id + " INDISPONÍVEL (sem snapshot há mais de " + timeoutMs / 1000 + " s) -> excluído da alocação");
            publisher.publish("energy.system", id, "ENERGY_NODE_UNAVAILABLE", round.get(), Map.of("nodeId", id));
        }

        if (state.markCentralOfflineIfStale(now, timeoutMs)) {
            oplog.add("Central INDISPONÍVEL (sem estado há mais de " + timeoutMs / 1000 + " s) -> défices sem reserva central");
            publisher.publish("energy.system", "central", "ENERGY_NODE_UNAVAILABLE", round.get(), Map.of("nodeId", "central"));
        }

        for (String id : state.evictOffline(now, removeAfterMs))
            oplog.add("Nó " + id + " REMOVIDO da rede (indisponível há mais de " + removeAfterMs / 1000 + " s)");

        List<NodeView> online = state.onlineNodes();
        if (online.isEmpty()) return;

        AllocationResult r = allocator.allocate(round.incrementAndGet(), online, state.liveCentral(now, timeoutMs));
        last = r;

        for (NodeView n : online)
            publisher.publish("energy.allocations", n.nodeId(), "ENERGY_ALLOCATION_PROPOSED", r.round(), NodeAllocation.of(r, n.nodeId()));
        if (r.fromCentralKwh() > 0)
            publisher.publish("energy.allocations", "central", "ENERGY_ALLOCATION_PROPOSED", r.round(), NodeAllocation.of(r, "central"));

        if (r.totalDeficitKwh() > 0 || !r.transfers().isEmpty())
            oplog.add(String.format("Ronda %d: excedente %.2f | défice %.2f | central %.2f | NÃO SATISFEITO %.2f kWh | %d transferências",
                    r.round(), r.totalSurplusKwh(), r.totalDeficitKwh(), r.fromCentralKwh(), r.unmetKwh(), r.transfers().size()));
    }

    public AllocationResult lastAllocation() { return last; }
}
