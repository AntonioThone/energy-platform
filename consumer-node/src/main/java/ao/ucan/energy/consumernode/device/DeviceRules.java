package ao.ucan.energy.consumernode.device;

/** Regras puras (sem Spring): perfis, energia por intervalo e estado derivado. */
public final class DeviceRules {
    private DeviceRules() { }

    public static boolean inWindow(Integer start, Integer end, int hour) {
        if (start == null || end == null || start.equals(end)) return true;
        return start < end ? hour >= start && hour < end      // ex.: 14h-18h
                           : hour >= start || hour < end;     // atravessa a meia-noite, ex.: 22h-6h
    }

    public static boolean operational(Device d) {
        return d.isEnabled() && d.getHealth() == Health.OK;
    }

    /** kWh consumidos no intervalo: potência (kW) x duty cycle x horas. Potência nominal ≠ consumo contínuo. */
    public static double consumptionKwh(Device d, int hour, double hours) {
        if (d.getType() != DeviceType.CONSUMPTION || !operational(d)) return 0;
        return inWindow(d.getStartHour(), d.getEndHour(), hour) ? d.getPowerKw() * d.getDutyCycle() * hours : 0;
    }

    public static double productionKwh(Device d, int hour, double hours) {
        if (d.getType() != DeviceType.PRODUCTION || !operational(d)) return 0;
        ProductionProfile p = d.getProductionProfile() == null ? ProductionProfile.CONSTANT : d.getProductionProfile();
        double factor = switch (p) {
            case SOLAR -> (hour >= 6 && hour < 18) ? Math.sin(Math.PI * (hour - 6 + 0.5) / 12) : 0;
            case WINDOW -> inWindow(d.getStartHour(), d.getEndHour(), hour) ? 1 : 0;
            case CONSTANT -> 1;
        };
        return d.getPowerKw() * factor * hours;
    }

    public static DeviceStatus status(Device d, int hour) {
        if (d.getHealth() == Health.FAULT) return DeviceStatus.INDISPONIVEL;
        return switch (d.getType()) {
            case CONSUMPTION -> !d.isEnabled() ? DeviceStatus.DESLIGADO
                    : inWindow(d.getStartHour(), d.getEndHour(), hour) ? DeviceStatus.ACTIVO : DeviceStatus.LIGADO;
            case PRODUCTION -> !d.isEnabled() ? DeviceStatus.INACTIVO
                    : productionKwh(d, hour, 1) > 0 ? DeviceStatus.ACTIVO : DeviceStatus.DISPONIVEL;
            case STORAGE -> d.isEnabled() ? DeviceStatus.ACTIVO : DeviceStatus.INACTIVO;
        };
    }
}
