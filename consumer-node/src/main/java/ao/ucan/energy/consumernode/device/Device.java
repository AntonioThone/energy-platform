package ao.ucan.energy.consumernode.device;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Uma tabela para os três tipos de dispositivo (single table).
 * Guardamos apenas o que o utilizador configura: enabled (interruptor) e health (avaria).
 * O estado mostrado (ACTIVO, LIGADO, ...) é derivado em DeviceRules.
 * Sem @Data: evita equals/hashCode/toString sobre todos os campos numa entidade JPA.
 */
@Entity
@Getter @Setter @NoArgsConstructor
public class Device {
    @Id
    private String id;
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "device_type")
    private DeviceType type;

    private boolean enabled = true;

    @Enumerated(EnumType.STRING)
    private Health health = Health.OK;

    /** 1 = alta, 3 = baixa. Usada no corte de carga. */
    private int priority = 2;

    /** Consumo: potência nominal (kW). Produção: capacidade (kW). */
    private double powerKw;

    /** Perfil de utilização: janela [startHour, endHour). null = sempre. */
    private Integer startHour;
    private Integer endHour;

    /** Fracção do tempo em que consome dentro da janela (ex.: frigorífico 0.4). */
    private double dutyCycle = 1.0;

    @Enumerated(EnumType.STRING)
    private ProductionProfile productionProfile;

    // Armazenamento
    private double capacityKwh;
    private double storedKwh;
    private double minReserveKwh;
    private double maxChargeKw;
    private double maxDischargeKw;
}
