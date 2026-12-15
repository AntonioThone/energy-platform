package ao.ucan.energy.coordinator.api;

import ao.ucan.energy.coordinator.allocation.AllocationResult;
import ao.ucan.energy.coordinator.allocation.ConfirmationTracker;
import ao.ucan.energy.coordinator.engine.CoordinatorEngine;
import ao.ucan.energy.coordinator.model.NodeView;
import ao.ucan.energy.coordinator.state.NetworkState;
import ao.ucan.energy.coordinator.state.OperationLog;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class NetworkController {
    private final NetworkState state;
    private final CoordinatorEngine engine;
    private final OperationLog oplog;
    private final ConfirmationTracker tracker;

    public NetworkController(NetworkState state, CoordinatorEngine engine, OperationLog oplog, ConfirmationTracker tracker) {
        this.state = state;
        this.engine = engine;
        this.oplog = oplog;
        this.tracker = tracker;
    }

    @GetMapping("/network")
    public NetworkView network() {
        return new NetworkView(state.allNodes(), state.centralView(), engine.lastAllocation(), state.stats(), tracker.stats());
    }

    /** Remoção administrativa de um nó (depois de parar o contentor; se o nó continuar activo, volta a registar-se). */
    @DeleteMapping("/network/nodes/{id}")
    public ResponseEntity<Void> removeNode(@PathVariable String id) {
        if (!state.remove(id)) return ResponseEntity.notFound().build();
        oplog.add("Nó " + id + " REMOVIDO da rede por pedido do operador");
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/log")
    public List<String> log() { return oplog.recent(); }

    public record NetworkView(List<NodeView> nodes, NetworkState.CentralView central,
                              AllocationResult lastAllocation, NetworkState.Stats stats,
                              ConfirmationTracker.Stats confirmations) { }
}
