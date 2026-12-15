package ao.ucan.energy.coordinator.model;

/** Vista do Coordinator sobre um nó: último balanço aceite, seq, quando foi visto e se está disponível. */
public record NodeView(String nodeId, NodeBalance balance, long lastSeq, long lastTick,
                       long lastSeenMillis, boolean online) {
    public NodeView offline() { return new NodeView(nodeId, balance, lastSeq, lastTick, lastSeenMillis, false); }
}
