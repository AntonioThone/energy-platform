package ao.ucan.energy.consumernode.api;

import ao.ucan.energy.consumernode.balance.NodeBalance;
import ao.ucan.energy.consumernode.engine.NodeEngine;
import ao.ucan.energy.consumernode.messaging.NodeAllocation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NodeController {
    private final NodeEngine engine;
    private final String nodeId;

    public NodeController(NodeEngine engine, @Value("${node.id}") String nodeId) {
        this.engine = engine;
        this.nodeId = nodeId;
    }

    @GetMapping("/node")
    public NodeInfo info() {
        return new NodeInfo(nodeId, engine.currentTick(), engine.currentHour(), engine.lastBalance(), engine.lastAllocation());
    }

    public record NodeInfo(String nodeId, long tick, int hourOfDay, NodeBalance balance, NodeAllocation lastAllocation) { }
}
