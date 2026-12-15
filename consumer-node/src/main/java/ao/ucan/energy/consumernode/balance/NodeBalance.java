package ao.ucan.energy.consumernode.balance;

import java.util.Map;

/** Balanço do nó num intervalo (tick). Todos os valores de energia em kWh. */
public record NodeBalance(
        int hourOfDay,
        double productionKwh,
        double consumptionKwh,
        Map<Integer, Double> consumptionByPriority,
        double batteryChargedKwh,
        double batteryDischargedKwh,
        double surplusKwh,                       // excedente disponível para a rede
        double deficitKwh,                       // necessidade a pedir à rede
        Map<Integer, Double> deficitByPriority,  // o défice fica nas prioridades mais baixas
        double storedKwh,
        double storageCapacityKwh,
        double storageAvailableKwh,              // o que a rede ainda pode tirar (acima da reserva, dentro do limite de descarga)
        double storageRoomKwh) { }               // o que a rede ainda pode meter (dentro do limite de carga)
