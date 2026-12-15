package ao.ucan.energy.central.engine;

import ao.ucan.energy.central.messaging.Messages.*;
import ao.ucan.energy.central.persistence.CentralStateEntity;
import ao.ucan.energy.central.persistence.CentralStateRepository;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Production & Reserve Central.
 * - Estado persistente (H2 próprio, num volume): ao arrancar recupera a configuração e a energia armazenada.
 * - A cada tick: a produção não fornecida vai para a reserva; o fornecido acima da produção sai da reserva.
 * - Nunca fornece abaixo da reserva mínima nem acima do limite de fornecimento (kW x horas do tick).
 */
@Slf4j
@Service
public class CentralEngine {
    private static final long ID = 1L;

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper json;
    private final CentralStateRepository repo;
    private final double hoursPerTick;
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis());
    private final Set<String> seen = Collections.newSetFromMap(new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) { return size() > 1000; }
    });

    private double productionCapacityKw, storageCapacityKwh, storedKwh, minReserveKwh, supplyLimitKw;
    private double pendingSuppliedKwh;
    private long tick;

    public CentralEngine(KafkaTemplate<String, String> kafka, ObjectMapper json, CentralStateRepository repo,
                         @Value("${central.production-capacity-kw:2}") double productionCapacityKw,
                         @Value("${central.storage-capacity-kwh:30}") double storageCapacityKwh,
                         @Value("${central.stored-kwh:15}") double storedKwh,
                         @Value("${central.min-reserve-kwh:5}") double minReserveKwh,
                         @Value("${central.supply-limit-kw:3}") double supplyLimitKw,
                         @Value("${sim.hours-per-tick:1}") double hoursPerTick) {
        this.kafka = kafka;
        this.json = json;
        this.repo = repo;
        this.productionCapacityKw = productionCapacityKw;
        this.storageCapacityKwh = storageCapacityKwh;
        this.storedKwh = storedKwh;
        this.minReserveKwh = minReserveKwh;
        this.supplyLimitKw = supplyLimitKw;
        this.hoursPerTick = hoursPerTick;
    }

    /** Ao arrancar: se já existe estado gravado, recupera-o; senão grava o estado inicial (das variáveis de ambiente). */
    @PostConstruct
    public synchronized void load() {
        Optional<CentralStateEntity> saved = repo.findById(ID);
        if (saved.isPresent()) {
            CentralStateEntity e = saved.get();
            productionCapacityKw = e.getProductionCapacityKw();
            storageCapacityKwh = e.getStorageCapacityKwh();
            storedKwh = e.getStoredKwh();
            minReserveKwh = e.getMinReserveKwh();
            supplyLimitKw = e.getSupplyLimitKw();
            log.info("Estado da Central RECUPERADO da BD: {} kWh armazenados, limite {} kW", r(storedKwh), supplyLimitKw);
        } else {
            persist();
            log.info("Estado inicial da Central gravado na BD");
        }
    }

    @Scheduled(fixedRateString = "${sim.tick-ms:5000}")
    public synchronized void onTick() {
        tick++;
        double production = productionCapacityKw * hoursPerTick;
        storedKwh = Math.max(0, Math.min(storageCapacityKwh, storedKwh + production - pendingSuppliedKwh));
        pendingSuppliedKwh = 0;
        persist();
        send("energy.node.events", "ENERGY_STORAGE_UPDATED", state());
    }

    public synchronized CentralState state() {
        return new CentralState(r(productionCapacityKw * hoursPerTick), r(storedKwh), storageCapacityKwh,
                minReserveKwh, r(supplyLimitKw * hoursPerTick));
    }

    public synchronized void configure(CentralConfig c) {
        if (c.productionCapacityKw() != null) productionCapacityKw = c.productionCapacityKw();
        if (c.storageCapacityKwh() != null) storageCapacityKwh = c.storageCapacityKwh();
        if (c.minReserveKwh() != null) minReserveKwh = c.minReserveKwh();
        if (c.supplyLimitKw() != null) supplyLimitKw = c.supplyLimitKw();
        persist();
        log.info("Configuração da central alterada e gravada: {}", c);
        send("energy.node.events", "ENERGY_STORAGE_UPDATED", state());
    }

    @KafkaListener(topics = "energy.allocations", groupId = "central")
    public void onAllocation(String message) {
        try {
            EventHeader h = json.readValue(message, EventHeader.class);
            if (!"ENERGY_ALLOCATION_PROPOSED".equals(h.eventType()) || !seen.add(h.eventId())) return;
            NodeAllocation a = json.readValue(message, AllocationEvent.class).payload();
            if (a == null || !"central".equals(a.nodeId())) return;

            double supplied;
            synchronized (this) {
                double limitLeft = supplyLimitKw * hoursPerTick - pendingSuppliedKwh;
                double energyLeft = productionCapacityKw * hoursPerTick + storedKwh - minReserveKwh - pendingSuppliedKwh;
                supplied = Math.max(0, Math.min(a.sentKwh(), Math.min(limitLeft, energyLeft)));
                pendingSuppliedKwh += supplied;
            }
            log.info("Ronda {}: pedido {} kWh, fornecido {} kWh", a.round(), a.sentKwh(), r(supplied));
            send("energy.allocations", "ENERGY_ALLOCATION_CONFIRMED",
                    new CentralConfirmation(a.round(), "central", a.sentKwh(), r(supplied)));
        } catch (Exception e) {
            log.warn("Mensagem inválida descartada: {}", e.getMessage());
        }
    }

    private void persist() {
        CentralStateEntity e = new CentralStateEntity();
        e.setId(ID);
        e.setProductionCapacityKw(productionCapacityKw);
        e.setStorageCapacityKwh(storageCapacityKwh);
        e.setStoredKwh(storedKwh);
        e.setMinReserveKwh(minReserveKwh);
        e.setSupplyLimitKw(supplyLimitKw);
        repo.save(e);
    }

    private void send(String topic, String eventType, Object payload) {
        var env = new EventEnvelope<>(UUID.randomUUID().toString(), eventType, "central",
                seq.incrementAndGet(), tick, Instant.now().toString(), 1, payload);
        try {
            kafka.send(topic, "central", json.writeValueAsString(env));
        } catch (Exception e) {
            log.warn("Kafka indisponível: {}", e.getMessage());
        }
    }

    private static double r(double v) { return Math.round(v * 1000) / 1000.0; }
}
