package ao.ucan.energy.consumernode.engine;

import ao.ucan.energy.consumernode.balance.BalanceCalculator;
import ao.ucan.energy.consumernode.balance.BalanceResult;
import ao.ucan.energy.consumernode.balance.NodeBalance;
import ao.ucan.energy.consumernode.device.Device;
import ao.ucan.energy.consumernode.device.DeviceRepository;
import ao.ucan.energy.consumernode.device.DeviceRules;
import ao.ucan.energy.consumernode.device.DeviceType;
import ao.ucan.energy.consumernode.messaging.NodeAllocation;
import ao.ucan.energy.consumernode.messaging.SnapshotPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Relógio simulado + um monitor por nó: o tick, a API e as alocações nunca se cruzam.
 * Orçamento por tick: depois da operação local, cada bateria só pode descarregar/carregar o que resta do seu limite em kW x horas.
 * Mesmo que cheguem duas propostas para o mesmo tick, o limite físico nunca é ultrapassado.
 */
@Service
public class NodeEngine {
    private final DeviceRepository repo;
    private final BalanceCalculator calculator;
    private final SnapshotPublisher publisher;
    private final int startHour;
    private final double hoursPerTick;
    private final long tickMs;
    private final AtomicLong tick = new AtomicLong();
    private final Map<String, double[]> budget = new HashMap<>();   // id -> {descarga restante kWh, carga restante kWh}
    private volatile NodeBalance last;
    private volatile NodeAllocation lastAllocation;

    public NodeEngine(DeviceRepository repo, BalanceCalculator calculator, SnapshotPublisher publisher,
                      @Value("${sim.start-hour:8}") int startHour,
                      @Value("${sim.hours-per-tick:1}") double hoursPerTick,
                      @Value("${sim.tick-ms:5000}") long tickMs) {
        this.repo = repo;
        this.calculator = calculator;
        this.publisher = publisher;
        this.startHour = startHour;
        this.hoursPerTick = hoursPerTick;
        this.tickMs = tickMs;
    }

    @Scheduled(fixedRateString = "${sim.tick-ms:5000}")
    public synchronized void onTick() {
        long t = tick.incrementAndGet();
        List<Device> devices = repo.findAll();
        BalanceResult result = calculator.calculate(devices, hourOf(t), hoursPerTick);

        budget.clear();
        List<Device> batteries = new ArrayList<>();
        for (Device d : devices) {
            Double s = result.newStoredKwh().get(d.getId());
            if (s == null) continue;
            double delta = s - d.getStoredKwh();                    // > 0 carregou, < 0 descarregou localmente
            budget.put(d.getId(), new double[] {
                    Math.max(0, d.getMaxDischargeKw() * hoursPerTick - Math.max(0, -delta)),
                    Math.max(0, d.getMaxChargeKw() * hoursPerTick - Math.max(0, delta)) });
            d.setStoredKwh(s);
            batteries.add(d);
        }
        repo.saveAll(batteries);

        NodeBalance prev = last;
        last = result.balance();
        publisher.publish(t, tickEventType(prev, last), last);
    }

    public synchronized NodeBalance recalculate(String eventType) {
        long t = tick.get();
        last = calculator.calculate(repo.findAll(), hourOf(t), hoursPerTick).balance();
        publisher.publish(t, eventType, last);
        return last;
    }

    /** Aplica a parte da alocação que toca às baterias: reserva mínima, capacidade e orçamento de kW do tick. Devolve {descarregado, carregado}. */
    public synchronized double[] applyAllocation(NodeAllocation a) {
        double dischargeLeft = a.batteryDischargeKwh(), chargeLeft = a.batteryChargeKwh();
        double discharged = 0, charged = 0;
        List<Device> batteries = repo.findAll().stream()
                .filter(d -> d.getType() == DeviceType.STORAGE && DeviceRules.operational(d)).toList();
        for (Device b : batteries) {
            double[] bud = budget.getOrDefault(b.getId(), new double[] {0, 0});
            if (dischargeLeft > 0) {
                double x = Math.min(Math.min(dischargeLeft, bud[0]), Math.max(0, b.getStoredKwh() - b.getMinReserveKwh()));
                b.setStoredKwh(b.getStoredKwh() - x);
                bud[0] -= x; dischargeLeft -= x; discharged += x;
            }
            if (chargeLeft > 0) {
                double y = Math.min(Math.min(chargeLeft, bud[1]), Math.max(0, b.getCapacityKwh() - b.getStoredKwh()));
                b.setStoredKwh(b.getStoredKwh() + y);
                bud[1] -= y; chargeLeft -= y; charged += y;
            }
            budget.put(b.getId(), bud);
        }
        repo.saveAll(batteries);
        lastAllocation = a;
        return new double[] { Math.round(discharged * 1000) / 1000.0, Math.round(charged * 1000) / 1000.0 };
    }

    public long currentTick() { return tick.get(); }
    public int currentHour() { return hourOf(tick.get()); }
    public NodeBalance lastBalance() { return last; }
    public NodeAllocation lastAllocation() { return lastAllocation; }

    private int hourOf(long t) {
        long simHours = (long) Math.floor(System.currentTimeMillis() / (double) tickMs * hoursPerTick);
        return (int) Math.floorMod(startHour + simHours, 24L);   // relógio comum: todos os nós vêem a mesma hora
    }

    private static String tickEventType(NodeBalance prev, NodeBalance b) {
        boolean wasDeficit = prev != null && prev.deficitKwh() > 0;
        boolean wasSurplus = prev != null && prev.surplusKwh() > 0;
        if (b.deficitKwh() > 0) return wasDeficit ? "ENERGY_REQUEST_CREATED" : "ENERGY_DEFICIT_DETECTED";
        if (b.surplusKwh() > 0) return wasSurplus ? "ENERGY_OFFER_CREATED" : "ENERGY_SURPLUS_DETECTED";
        return "ENERGY_CONSUMPTION_UPDATED";
    }
}
