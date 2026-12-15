package ao.ucan.energy.coordinator.model;

/** Estado publicado pela Production & Reserve Central (valores para o intervalo, em kWh). */
public record CentralState(double productionKwh, double storedKwh, double storageCapacityKwh,
                           double minReserveKwh, double supplyLimitKwh) {
    /** Pode fornecer: produção + reserva acima do mínimo, limitado ao limite de fornecimento. */
    public double availableKwh() {
        return Math.min(supplyLimitKwh, productionKwh + Math.max(0, storedKwh - minReserveKwh));
    }
}
