package ao.ucan.energy.consumernode.messaging;

public record Transfer(String from, String to, double kwh, String kind, int priority) { }
