package ao.ucan.energy.coordinator.model;

import java.util.Map;

/** Cópia do contrato publicado pelos Consumer Nodes (os serviços não partilham código, só o contrato). */
public record NodeBalance(
        int hourOfDay, double productionKwh, double consumptionKwh,
        Map<Integer, Double> consumptionByPriority,
        double batteryChargedKwh, double batteryDischargedKwh,
        double surplusKwh, double deficitKwh, Map<Integer, Double> deficitByPriority,
        double storedKwh, double storageCapacityKwh, double storageAvailableKwh, double storageRoomKwh) { }
