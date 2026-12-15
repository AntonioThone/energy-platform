package ao.ucan.energy.coordinator.state;

import ao.ucan.energy.coordinator.messaging.CentralEvent;
import ao.ucan.energy.coordinator.messaging.NodeEvent;
import ao.ucan.energy.coordinator.model.CentralState;
import ao.ucan.energy.coordinator.model.NodeView;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Estado distribuído visto pelo Coordinator. É eventualmente consistente: reconstrói-se a partir dos snapshots,
 * e depois de um reinício recupera tudo num tick.
 * - Duplicados: conjunto dos últimos 10 000 eventIds.
 * - Fora de ordem / atrasados: um seq <= último seq aceite do nó é descartado (ConcurrentHashMap.compute é atómico por nó).
 */
@Component
public class NetworkState {
    private final ConcurrentHashMap<String, NodeView> nodes = new ConcurrentHashMap<>();
    private final Map<String, Boolean> seen = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 10_000; }
    });
    private final AtomicLong accepted = new AtomicLong();
    private final AtomicLong duplicates = new AtomicLong();
    private final AtomicLong outOfOrder = new AtomicLong();
    private final AtomicLong invalid = new AtomicLong();
    private volatile CentralView central;
    private final OperationLog oplog;

    public NetworkState(OperationLog oplog) { this.oplog = oplog; }

    public record CentralView(CentralState state, long lastSeq, long lastSeenMillis) { }
    public record Stats(long accepted, long duplicates, long outOfOrder, long invalid) { }

    public boolean isDuplicate(String eventId) {
        if (seen.putIfAbsent(eventId, Boolean.TRUE) != null) {
            duplicates.incrementAndGet();
            return true;
        }
        return false;
    }

    public void applyNode(NodeEvent e) {
        AtomicBoolean stale = new AtomicBoolean(), recovered = new AtomicBoolean(), isNew = new AtomicBoolean();
        nodes.compute(e.nodeId(), (id, old) -> {
            if (old != null && e.seq() <= old.lastSeq()) { stale.set(true); return old; }
            if (old == null) isNew.set(true);
            else if (!old.online()) recovered.set(true);
            return new NodeView(id, e.payload(), e.seq(), e.tick(), System.currentTimeMillis(), true);
        });
        if (stale.get()) {
            outOfOrder.incrementAndGet();
            oplog.add("Evento atrasado/fora de ordem descartado: " + e.nodeId() + " seq=" + e.seq());
            return;
        }
        accepted.incrementAndGet();
        if (isNew.get()) oplog.add("Nó " + e.nodeId() + " registado");
        if (recovered.get()) oplog.add("Nó " + e.nodeId() + " RECUPERADO");
    }

    public synchronized void applyCentral(CentralEvent e) {
        if (central != null && e.seq() <= central.lastSeq()) { outOfOrder.incrementAndGet(); return; }
        if (central == null) oplog.add("Central registada");
        central = new CentralView(e.payload(), e.seq(), System.currentTimeMillis());
        accepted.incrementAndGet();
    }

    /** Marca como indisponíveis os nós sem snapshot há mais de timeoutMs. Devolve os que mudaram agora. */
    public List<String> markStaleOffline(long now, long timeoutMs) {
        List<String> changed = new ArrayList<>();
        for (String id : nodes.keySet()) {
            AtomicBoolean flipped = new AtomicBoolean();
            nodes.computeIfPresent(id, (k, v) -> {
                if (v.online() && now - v.lastSeenMillis() > timeoutMs) { flipped.set(true); return v.offline(); }
                return v;
            });
            if (flipped.get()) changed.add(id);
        }
        return changed;
    }

    public List<NodeView> onlineNodes() {
        return nodes.values().stream().filter(NodeView::online)
                .sorted(Comparator.comparing(NodeView::nodeId)).toList();
    }

    public List<NodeView> allNodes() {
        return nodes.values().stream().sorted(Comparator.comparing(NodeView::nodeId)).toList();
    }

    public CentralState liveCentral(long now, long timeoutMs) {
        CentralView c = central;
        return c != null && now - c.lastSeenMillis() <= timeoutMs ? c.state() : null;
    }

    public CentralView centralView() { return central; }
    public void countInvalid() { invalid.incrementAndGet(); }
    public Stats stats() { return new Stats(accepted.get(), duplicates.get(), outOfOrder.get(), invalid.get()); }
}
