package ao.ucan.energy.coordinator.api;

import ao.ucan.energy.coordinator.allocation.AllocationResult;
import ao.ucan.energy.coordinator.engine.CoordinatorEngine;
import ao.ucan.energy.coordinator.model.NodeView;
import ao.ucan.energy.coordinator.state.NetworkState;
import ao.ucan.energy.coordinator.state.OperationLog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class NetworkController {
    private final NetworkState state;
    private final CoordinatorEngine engine;
    private final OperationLog oplog;

    public NetworkController(NetworkState state, CoordinatorEngine engine, OperationLog oplog) {
        this.state = state;
        this.engine = engine;
        this.oplog = oplog;
    }

    @GetMapping("/network")
    public NetworkView network() {
        return new NetworkView(state.allNodes(), state.centralView(), engine.lastAllocation(), state.stats());
    }

    @GetMapping("/log")
    public List<String> log() { return oplog.recent(); }

    public record NetworkView(List<NodeView> nodes, NetworkState.CentralView central,
                              AllocationResult lastAllocation, NetworkState.Stats stats) { }
}
