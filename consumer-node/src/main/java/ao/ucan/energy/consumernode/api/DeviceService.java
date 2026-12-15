package ao.ucan.energy.consumernode.api;

import ao.ucan.energy.consumernode.device.*;
import ao.ucan.energy.consumernode.engine.NodeEngine;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

/** Cada alteração é feita com o monitor do motor: não se cruza com um tick a meio. */
@Service
public class DeviceService {
    private final DeviceRepository repo;
    private final NodeEngine engine;

    public DeviceService(DeviceRepository repo, NodeEngine engine) {
        this.repo = repo;
        this.engine = engine;
    }

    public List<DeviceView> list() {
        int h = engine.currentHour();
        return repo.findAll().stream().map(d -> DeviceView.of(d, h)).toList();
    }

    public DeviceView get(String id) { return DeviceView.of(find(id), engine.currentHour()); }

    public DeviceView create(DeviceRequest req) {
        synchronized (engine) {
            Device d = new Device();
            d.setId(UUID.randomUUID().toString());
            apply(d, req);
            return saveAndRecalculate(d);
        }
    }

    public DeviceView update(String id, DeviceRequest req) {
        synchronized (engine) {
            Device d = find(id);
            apply(d, req);
            return saveAndRecalculate(d);
        }
    }

    public void delete(String id) {
        synchronized (engine) {
            Device d = find(id);
            repo.delete(d);
            engine.recalculate(eventFor(d));
        }
    }

    public DeviceView setEnabled(String id, boolean enabled) {
        synchronized (engine) {
            Device d = find(id);
            d.setEnabled(enabled);
            return saveAndRecalculate(d);
        }
    }

    public DeviceView setHealth(String id, Health health) {
        synchronized (engine) {
            Device d = find(id);
            d.setHealth(health);
            return saveAndRecalculate(d);
        }
    }

    private DeviceView saveAndRecalculate(Device d) {
        validate(d);
        repo.save(d);
        engine.recalculate(eventFor(d));
        return DeviceView.of(d, engine.currentHour());
    }

    private Device find(String id) {
        return repo.findById(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Dispositivo não encontrado: " + id));
    }

    private static void apply(Device d, DeviceRequest r) {
        d.setName(r.name());
        d.setType(r.type());
        d.setEnabled(r.enabled() == null || r.enabled());
        d.setPriority(r.priority() == null ? 2 : r.priority());
        d.setPowerKw(r.powerKw());
        d.setStartHour(r.startHour());
        d.setEndHour(r.endHour());
        d.setDutyCycle(r.dutyCycle() == null ? 1.0 : r.dutyCycle());
        d.setProductionProfile(r.productionProfile());
        d.setCapacityKwh(r.capacityKwh());
        d.setStoredKwh(r.storedKwh());
        d.setMinReserveKwh(r.minReserveKwh());
        d.setMaxChargeKw(r.maxChargeKw());
        d.setMaxDischargeKw(r.maxDischargeKw());
    }

    private static void validate(Device d) {
        if (d.getType() == DeviceType.STORAGE &&
                (d.getCapacityKwh() <= 0 || d.getMinReserveKwh() > d.getCapacityKwh() || d.getStoredKwh() > d.getCapacityKwh())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Bateria inválida: capacidade > 0, reserva e energia armazenada <= capacidade");
        }
    }

    private static String eventFor(Device d) {
        return switch (d.getType()) {
            case CONSUMPTION -> "ENERGY_CONSUMPTION_UPDATED";
            case PRODUCTION -> "ENERGY_PRODUCTION_UPDATED";
            case STORAGE -> "ENERGY_STORAGE_UPDATED";
        };
    }
}
