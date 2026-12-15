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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/** Relógio simulado + um monitor por nó: o tick, as alterações via API e as alocações da rede nunca se cruzam. */
@Service
public class NodeEngine {
    private final DeviceRepository repo;
    private final BalanceCalculator calculator;
    private final SnapshotPublisher publisher;
    private final int startHour;
    private final double hoursPerTick;
    private final AtomicLong tick = new AtomicLong();
    private volatile NodeBalance last;
    private volatile NodeAllocation lastAllocation;

    public NodeEngine(DeviceRepository repo, BalanceCalculator calculator, SnapshotPublisher publisher,
                      @Value("${sim.start-hour:8}") int startHour,
                      @Value("${sim.hours-per-tick:1}") double hoursPerTick) {
        this.repo = repo;
        this.calculator = calculator;
        this.publisher = publisher;
        this.startHour = startHour;
        this.hoursPerTick = hoursPerTick;
    }

    @Scheduled(fixedRateString = "${sim.tick-ms:5000}")
    public synchronized void onTick() {
        long t = tick.incrementAndGet();
        List<Device> devices = repo.findAll();
        BalanceResult result = calculator.calculate(devices, hourOf(t), hoursPerTick);
        List<Device> batteries = new ArrayList<>();
        for (Device d : devices) {
            Double s = result.newStoredKwh().get(d.getId());
            if (s != null) { d.setStoredKwh(s); batteries.add(d); }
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

    /** Aplica a parte da alocação que mexe nas baterias deste nó. Respeita sempre a reserva mínima e a capacidade. Devolve {descarregado, carregado}. */
    public synchronized double[] applyAllocation(NodeAllocation a) {
        double dischargeLeft = a.batteryDischargeKwh(), chargeLeft = a.batteryChargeKwh();
        double discharged = 0, charged = 0;
        List<Device> batteries = repo.findAll().stream()
                .filter(d -> d.getType() == DeviceType.STORAGE && DeviceRules.operational(d)).toList();
        for (Device b : batteries) {
            if (dischargeLeft > 0) {
                double x = Math.min(dischargeLeft, Math.max(0, b.getStoredKwh() - b.getMinReserveKwh()));
                b.setStoredKwh(b.getStoredKwh() - x);
                dischargeLeft -= x;
                discharged += x;
            }
            if (chargeLeft > 0) {
                double y = Math.min(chargeLeft, Math.max(0, b.getCapacityKwh() - b.getStoredKwh()));
                b.setStoredKwh(b.getStoredKwh() + y);
                chargeLeft -= y;
                charged += y;
            }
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
        return (int) Math.floorMod(startHour + (long) Math.floor(t * hoursPerTick), 24L);
    }

    private static String tickEventType(NodeBalance prev, NodeBalance b) {
        boolean wasDeficit = prev != null && prev.deficitKwh() > 0;
        boolean wasSurplus = prev != null && prev.surplusKwh() > 0;
        if (b.deficitKwh() > 0) return wasDeficit ? "ENERGY_REQUEST_CREATED" : "ENERGY_DEFICIT_DETECTED";
        if (b.surplusKwh() > 0) return wasSurplus ? "ENERGY_OFFER_CREATED" : "ENERGY_SURPLUS_DETECTED";
        return "ENERGY_CONSUMPTION_UPDATED";
    }
}
