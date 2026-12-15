package ao.ucan.energy.coordinator.allocation;

/** kind: SURPLUS (excedente de um nó) | BATTERY (bateria de um nó) | CENTRAL | CHARGE (excedente que vai carregar outra bateria). */
public record Transfer(String from, String to, double kwh, String kind, int priority) { }
