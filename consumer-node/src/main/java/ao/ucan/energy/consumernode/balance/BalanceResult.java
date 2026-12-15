package ao.ucan.energy.consumernode.balance;

import java.util.Map;

/** Resultado do cálculo: o balanço e o novo nível de cada bateria. */
public record BalanceResult(NodeBalance balance, Map<String, Double> newStoredKwh) { }
