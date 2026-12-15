package ao.ucan.energy.coordinator.allocation;

import ao.ucan.energy.coordinator.messaging.ConfirmationPayload;
import ao.ucan.energy.coordinator.state.OperationLog;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Fecha o ciclo PROPOSED -> CONFIRMED.
 * - register(): guarda o que foi proposto a cada participante ANTES de publicar (uma confirmação nunca chega antes do registo).
 * - confirm(): compara o proposto com o aplicado; diferenças > 1 Wh ficam registadas como divergência.
 * - Uma ronda fica aberta durante 3 rondas; quem não confirmou nesse tempo é registado como "NÃO confirmou".
 * Confirmações repetidas ou de rondas já fechadas são ignoradas (idempotência).
 */
@Component
public class ConfirmationTracker {
    private static final double EPS = 0.001;
    private static final int WINDOW = 3;

    private final OperationLog oplog;
    private final Map<Long, Map<String, NodeAllocation>> pending = new LinkedHashMap<>();
    private final Map<Long, int[]> counts = new HashMap<>();   // ronda -> {esperadas, confirmadas}
    private long confirmed, divergences, missing;
    private String lastRound = "—";

    public ConfirmationTracker(OperationLog oplog) { this.oplog = oplog; }

    public record Stats(long confirmed, long divergences, long missing, String lastRound) { }

    public synchronized void register(long round, Map<String, NodeAllocation> proposals) {
        pending.put(round, new HashMap<>(proposals));
        counts.put(round, new int[] { proposals.size(), 0 });

        Iterator<Map.Entry<Long, Map<String, NodeAllocation>>> it = pending.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Map<String, NodeAllocation>> e = it.next();
            if (e.getKey() > round - WINDOW) continue;
            for (String nodeId : e.getValue().keySet()) {
                missing++;
                oplog.add("Ronda " + e.getKey() + ": " + nodeId + " NÃO confirmou a alocação");
            }
            int[] c = counts.remove(e.getKey());
            if (c != null) lastRound = "ronda " + e.getKey() + ": " + c[1] + "/" + c[0] + " confirmadas";
            it.remove();
        }
    }

    public synchronized void confirm(ConfirmationPayload c) {
        if (c == null || c.round() == null || c.nodeId() == null) return;
        Map<String, NodeAllocation> roundProposals = pending.get(c.round());
        NodeAllocation p = roundProposals == null ? null : roundProposals.remove(c.nodeId());
        if (p == null) return;                                   // repetida ou ronda já fechada
        confirmed++;
        counts.get(c.round())[1]++;

        double proposed, applied;
        String what;
        if ("central".equals(c.nodeId())) {
            proposed = p.sentKwh();
            applied = nz(c.suppliedKwh());
            what = "fornecimento da central";
        } else {
            proposed = p.batteryDischargeKwh() + p.batteryChargeKwh();
            applied = nz(c.batteryDischargedKwh()) + nz(c.batteryChargedKwh());
            what = "operação de bateria";
        }
        if (Math.abs(proposed - applied) > EPS) {
            divergences++;
            oplog.add(String.format("Ronda %d: %s aplicou %.2f de %.2f kWh propostos (%s)",
                    c.round(), c.nodeId(), applied, proposed, what));
        }
    }

    public synchronized Stats stats() { return new Stats(confirmed, divergences, missing, lastRound); }

    private static double nz(Double v) { return v == null ? 0 : v; }
}
