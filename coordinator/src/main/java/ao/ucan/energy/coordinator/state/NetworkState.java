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
 * Estado distribuído visto pelo Coordinator (eventualmente consistente, reconstruído a partir dos snapshots).
 * - Duplicados: janela dos últimos 10 000 eventIds.
 * - Atrasados / fora de ordem: seq <= último seq aceite -> descartado (compute atómico por nó).
 * - Disponibilidade: nós e Central sem estado há mais de timeoutMs -> offline.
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

    public record CentralView(CentralState state, long lastSeq, long lastSeenMillis, boolean online) { }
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
        else if (!central.online()) oplog.add("Central RECUPERADA");
        central = new CentralView(e.payload(), e.seq(), System.currentTimeMillis(), true);
        accepted.incrementAndGet();
    }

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

    /** true se a Central passou agora a indisponível. */
    public synchronized boolean markCentralOfflineIfStale(long now, long timeoutMs) {
        if (central != null && central.online() && now - central.lastSeenMillis() > timeoutMs) {
            central = new CentralView(central.state(), central.lastSeq(), central.lastSeenMillis(), false);
            return true;
        }
        return false;
    }

    /** Remove da vista os nós indisponíveis há mais de removeAfterMs. Devolve os removidos. */
    public List<String> evictOffline(long now, long removeAfterMs) {
        List<String> removed = new ArrayList<>();
        for (String id : nodes.keySet()) {
            AtomicBoolean gone = new AtomicBoolean();
            nodes.computeIfPresent(id, (k, v) -> {
                if (!v.online() && now - v.lastSeenMillis() > removeAfterMs) { gone.set(true); return null; }
                return v;
            });
            if (gone.get()) removed.add(id);
        }
        return removed;
    }

    public boolean remove(String id) { return nodes.remove(id) != null; }

    public List<NodeView> onlineNodes() {
        return nodes.values().stream().filter(NodeView::online)
                .sorted(Comparator.comparing(NodeView::nodeId)).toList();
    }

    public List<NodeView> allNodes() {
        return nodes.values().stream().sorted(Comparator.comparing(NodeView::nodeId)).toList();
    }

    public CentralState liveCentral(long now, long timeoutMs) {
        CentralView c = central;
        return c != null && c.online() && now - c.lastSeenMillis() <= timeoutMs ? c.state() : null;
    }

    public CentralView centralView() { return central; }
    public void countInvalid() { invalid.incrementAndGet(); }
    public Stats stats() { return new Stats(accepted.get(), duplicates.get(), outOfOrder.get(), invalid.get()); }
}
