package ao.ucan.energy.consumernode.api;

import ao.ucan.energy.consumernode.device.DeviceType;
import ao.ucan.energy.consumernode.device.ProductionProfile;
import jakarta.validation.constraints.*;

/**
 * Campos numéricos como Double: no Jackson 3, um primitivo em falta no JSON dá erro (FAIL_ON_NULL_FOR_PRIMITIVES).
 * O construtor compacto normaliza os valores em falta para 0.
 */
public record DeviceRequest(
        @NotBlank String name,
        @NotNull DeviceType type,
        Boolean enabled,
        @Min(1) @Max(3) Integer priority,
        @PositiveOrZero Double powerKw,
        @Min(0) @Max(23) Integer startHour,
        @Min(0) @Max(24) Integer endHour,
        @DecimalMin("0.0") @DecimalMax("1.0") Double dutyCycle,
        ProductionProfile productionProfile,
        @PositiveOrZero Double capacityKwh,
        @PositiveOrZero Double storedKwh,
        @PositiveOrZero Double minReserveKwh,
        @PositiveOrZero Double maxChargeKw,
        @PositiveOrZero Double maxDischargeKw) {

    public DeviceRequest {
        powerKw = zero(powerKw);
        capacityKwh = zero(capacityKwh);
        storedKwh = zero(storedKwh);
        minReserveKwh = zero(minReserveKwh);
        maxChargeKw = zero(maxChargeKw);
        maxDischargeKw = zero(maxDischargeKw);
    }

    private static Double zero(Double v) { return v == null ? 0.0 : v; }
}
