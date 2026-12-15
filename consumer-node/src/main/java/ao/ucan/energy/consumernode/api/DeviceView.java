package ao.ucan.energy.consumernode.api;

import ao.ucan.energy.consumernode.device.Device;
import ao.ucan.energy.consumernode.device.DeviceRules;
import ao.ucan.energy.consumernode.device.DeviceStatus;

/** energyKwh: consumo ou produção na hora actual; para baterias, a energia armazenada. */
public record DeviceView(Device device, DeviceStatus status, double energyKwh) {
    static DeviceView of(Device d, int hour) {
        double kwh = switch (d.getType()) {
            case CONSUMPTION -> DeviceRules.consumptionKwh(d, hour, 1);
            case PRODUCTION -> DeviceRules.productionKwh(d, hour, 1);
            case STORAGE -> d.getStoredKwh();
        };
        return new DeviceView(d, DeviceRules.status(d, hour), Math.round(kwh * 1000) / 1000.0);
    }
}
