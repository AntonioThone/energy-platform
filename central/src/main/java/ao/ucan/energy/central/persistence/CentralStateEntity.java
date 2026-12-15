package ao.ucan.energy.central.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Estado persistente da Central: uma única linha (id = 1) com a configuração e a energia armazenada. */
@Entity
@Getter @Setter @NoArgsConstructor
public class CentralStateEntity {
    @Id
    private Long id;
    private double productionCapacityKw;
    private double storageCapacityKwh;
    private double storedKwh;
    private double minReserveKwh;
    private double supplyLimitKw;
}
