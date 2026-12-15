package ao.ucan.energy.consumernode.balance;

import ao.ucan.energy.consumernode.device.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BalanceCalculatorTest {
    private final BalanceCalculator calc = new BalanceCalculator();

    private static Device device(DeviceType type, String name) {
        Device d = new Device();
        d.setId(UUID.randomUUID().toString());
        d.setName(name);
        d.setType(type);
        return d;
    }

    private static Device consumer(String name, double kw, int prio, Integer start, Integer end) {
        Device d = device(DeviceType.CONSUMPTION, name);
        d.setPowerKw(kw); d.setPriority(prio); d.setStartHour(start); d.setEndHour(end);
        return d;
    }

    @Test
    void arCondicionadoForaDoPerfilNaoConsome() {
        Device ac = consumer("Ar condicionado", 1.5, 2, 14, 18);
        assertEquals(0.0, calc.calculate(List.of(ac), 12, 1).balance().consumptionKwh(), 1e-9);
        assertEquals(DeviceStatus.LIGADO, DeviceRules.status(ac, 12));
        assertEquals(1.5, calc.calculate(List.of(ac), 15, 1).balance().consumptionKwh(), 1e-9);
        assertEquals(DeviceStatus.ACTIVO, DeviceRules.status(ac, 15));
    }

    @Test
    void bateriaRespeitaReservaMinima() {
        Device carga = consumer("Carga", 2.0, 1, null, null);
        Device bat = device(DeviceType.STORAGE, "Bateria");
        bat.setCapacityKwh(5); bat.setStoredKwh(1.2); bat.setMinReserveKwh(1.0);
        bat.setMaxChargeKw(3); bat.setMaxDischargeKw(3);

        BalanceResult r = calc.calculate(List.of(carga, bat), 12, 1);
        assertEquals(0.2, r.balance().batteryDischargedKwh(), 1e-9);
        assertEquals(1.8, r.balance().deficitKwh(), 1e-9);
        assertEquals(1.0, r.newStoredKwh().get(bat.getId()), 1e-9);
    }

    @Test
    void defeceFicaNaPrioridadeMaisBaixa() {
        Device frigorifico = consumer("Frigorífico", 0.8, 1, null, null);
        Device tv = consumer("Televisor", 0.5, 3, null, null);
        Device gerador = device(DeviceType.PRODUCTION, "Gerador");
        gerador.setPowerKw(1.0); gerador.setProductionProfile(ProductionProfile.CONSTANT);

        NodeBalance b = calc.calculate(List.of(frigorifico, tv, gerador), 12, 1).balance();
        assertEquals(0.0, b.deficitByPriority().get(1), 1e-9);
        assertEquals(0.3, b.deficitByPriority().get(3), 1e-9);
    }

    @Test
    void dispositivoAvariadoNaoConta() {
        Device frigorifico = consumer("Frigorífico", 0.2, 1, null, null);
        frigorifico.setHealth(Health.FAULT);
        assertEquals(0.0, calc.calculate(List.of(frigorifico), 12, 1).balance().consumptionKwh(), 1e-9);
        assertEquals(DeviceStatus.INDISPONIVEL, DeviceRules.status(frigorifico, 12));
    }
}
