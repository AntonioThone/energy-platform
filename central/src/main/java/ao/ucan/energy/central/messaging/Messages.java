package ao.ucan.energy.central.messaging;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

/** Contratos usados pela Central (cópia do contrato, não código partilhado). */
public final class Messages {
    private Messages() { }

    public record EventEnvelope<T>(String eventId, String eventType, String nodeId, long seq, long tick,
                                   String occurredAt, int schemaVersion, T payload) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record EventHeader(String eventId, String eventType, String nodeId, long seq, long tick) { }

    public record Transfer(String from, String to, double kwh, String kind, int priority) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NodeAllocation(long round, String nodeId, double receivedKwh, double sentKwh,
                                 double batteryDischargeKwh, double batteryChargeKwh,
                                 Map<Integer, Double> unmetByPriority, List<Transfer> transfers) { }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AllocationEvent(String eventId, String eventType, String nodeId, long seq, long tick,
                                  String occurredAt, int schemaVersion, NodeAllocation payload) { }

    /** Estado publicado em energy.node.events com nodeId = "central". */
    public record CentralState(double productionKwh, double storedKwh, double storageCapacityKwh,
                               double minReserveKwh, double supplyLimitKwh) { }

    public record CentralConfirmation(long round, String nodeId, double requestedKwh, double suppliedKwh) { }

    /** Configuração em runtime (campos null não são alterados). */
    public record CentralConfig(Double productionCapacityKw, Double storageCapacityKwh,
                                Double minReserveKwh, Double supplyLimitKw) { }
}
