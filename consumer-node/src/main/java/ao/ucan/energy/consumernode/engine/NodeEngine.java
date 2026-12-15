package ao.ucan.energy.consumernode.engine;

import ao.ucan.energy.consumernode.balance.BalanceCalculator;
import ao.ucan.energy.consumernode.balance.BalanceResult;
import ao.ucan.energy.consumernode.balance.NodeBalance;
import ao.ucan.energy.consumernode.device.Device;
import ao.ucan.energy.consumernode.device.DeviceRepository;
import ao.ucan.energy.consumernode.messaging.SnapshotPublisher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Relógio simulado do nó: 1 tick = hoursPerTick horas simuladas, a cada tick-ms reais.
 * Os métodos são synchronized: um monitor por nó serializa o tick e as alterações de dispositivos (sem lost updates).
 */
@Service
public class NodeEngine {
    private final DeviceRepository repo;
    private final BalanceCalculator calculator;
    private final SnapshotPublisher publisher;
    private final int startHour;
    private final double hoursPerTick;
    private final AtomicLong tick = new AtomicLong();
    private volatile NodeBalance last;

    public NodeEngine(DeviceRepository repo, BalanceCalculator calculator, SnapshotPublisher publisher,
                      @Value("${sim.start-hour:8}") int startHour,
                      @Value("${sim.hours-per-tick:1}") double hoursPerTick) {
        this.repo = repo;
        this.calculator = calculator;
        this.publisher = publisher;
        this.startHour = startHour;
        this.hoursPerTick = hoursPerTick;
    }

    /** A cada tick: avança o relógio, aplica a carga/descarga local das baterias e publica o snapshot (serve também de heartbeat). */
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

        last = result.balance();
        publisher.publish(t, tickEventType(last), last);
    }

    /** Depois de alterar um dispositivo: recalcula já e publica (sem avançar o relógio nem mexer nas baterias). */
    public synchronized NodeBalance recalculate(String eventType) {
        long t = tick.get();
        last = calculator.calculate(repo.findAll(), hourOf(t), hoursPerTick).balance();
        publisher.publish(t, eventType, last);
        return last;
    }

    public long currentTick() { return tick.get(); }
    public int currentHour() { return hourOf(tick.get()); }
    public NodeBalance lastBalance() { return last; }

    private int hourOf(long t) {
        return (int) Math.floorMod(startHour + (long) Math.floor(t * hoursPerTick), 24L);
    }

    private static String tickEventType(NodeBalance b) {
        if (b.deficitKwh() > 0) return "ENERGY_DEFICIT_DETECTED";
        if (b.surplusKwh() > 0) return "ENERGY_SURPLUS_DETECTED";
        return "ENERGY_CONSUMPTION_UPDATED";
    }
}
