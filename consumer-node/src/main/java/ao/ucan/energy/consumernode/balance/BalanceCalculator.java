package ao.ucan.energy.consumernode.balance;

import ao.ucan.energy.consumernode.device.Device;
import ao.ucan.energy.consumernode.device.DeviceRules;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Função pura: dispositivos + hora + duração do intervalo -> balanço.
 * Ordem local: 1) produção cobre o consumo; 2) excedente carrega as baterias locais (até ao limite de carga e à capacidade);
 * 3) défice descarrega as baterias locais (só acima da reserva mínima, até ao limite de descarga);
 * 4) o défice que sobra é atribuído às prioridades mais baixas primeiro.
 * Energia (kWh) = potência (kW) x horas.
 */
@Component
public class BalanceCalculator {

    public BalanceResult calculate(List<Device> devices, int hour, double hours) {
        Map<Integer, Double> consByP = priorities();
        double prod = 0;
        List<Device> batteries = new ArrayList<>();

        for (Device d : devices) {
            switch (d.getType()) {
                case CONSUMPTION -> consByP.merge(clamp(d.getPriority()), DeviceRules.consumptionKwh(d, hour, hours), Double::sum);
                case PRODUCTION -> prod += DeviceRules.productionKwh(d, hour, hours);
                case STORAGE -> { if (DeviceRules.operational(d)) batteries.add(d); }
            }
        }
        double cons = sum(consByP);

        Map<String, Double> stored = new LinkedHashMap<>();
        Map<String, Double> chargedBy = new HashMap<>();
        Map<String, Double> dischargedBy = new HashMap<>();
        for (Device b : batteries) stored.put(b.getId(), b.getStoredKwh());

        Map<Integer, Double> deficitByP = priorities();
        double charged = 0, discharged = 0, surplus = 0;

        if (prod >= cons) {
            double rest = prod - cons;
            for (Device b : batteries) {
                double s = stored.get(b.getId());
                double room = Math.min(b.getCapacityKwh() - s, b.getMaxChargeKw() * hours);
                double x = Math.min(rest, Math.max(0, room));
                stored.put(b.getId(), s + x);
                chargedBy.put(b.getId(), x);
                rest -= x;
                charged += x;
            }
            surplus = rest;
        } else {
            double need = cons - prod;
            for (Device b : batteries) {
                double s = stored.get(b.getId());
                double avail = Math.min(s - b.getMinReserveKwh(), b.getMaxDischargeKw() * hours);
                double x = Math.min(need, Math.max(0, avail));
                stored.put(b.getId(), s - x);
                dischargedBy.put(b.getId(), x);
                need -= x;
                discharged += x;
            }
            double supply = prod + discharged;
            for (int p = 1; p <= 3; p++) {              // prioridade 1 é servida primeiro
                double served = Math.min(supply, consByP.get(p));
                supply -= served;
                deficitByP.put(p, consByP.get(p) - served);
            }
        }

        double storedTotal = 0, capacity = 0, available = 0, room = 0;
        for (Device b : batteries) {
            double s = stored.get(b.getId());
            storedTotal += s;
            capacity += b.getCapacityKwh();
            available += Math.max(0, Math.min(s - b.getMinReserveKwh(),
                    b.getMaxDischargeKw() * hours - dischargedBy.getOrDefault(b.getId(), 0.0)));
            room += Math.max(0, Math.min(b.getCapacityKwh() - s,
                    b.getMaxChargeKw() * hours - chargedBy.getOrDefault(b.getId(), 0.0)));
        }

        NodeBalance balance = new NodeBalance(hour, r(prod), r(cons), round(consByP),
                r(charged), r(discharged), r(surplus), r(sum(deficitByP)), round(deficitByP),
                r(storedTotal), r(capacity), r(available), r(room));
        return new BalanceResult(balance, stored);
    }

    private static Map<Integer, Double> priorities() {
        Map<Integer, Double> m = new TreeMap<>();
        for (int p = 1; p <= 3; p++) m.put(p, 0.0);
        return m;
    }

    private static int clamp(int p) { return Math.max(1, Math.min(3, p)); }

    private static double sum(Map<Integer, Double> m) {
        return m.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    private static double r(double v) { return Math.round(v * 1000) / 1000.0; }

    private static Map<Integer, Double> round(Map<Integer, Double> m) {
        Map<Integer, Double> out = new TreeMap<>();
        m.forEach((k, v) -> out.put(k, r(v)));
        return out;
    }
}
