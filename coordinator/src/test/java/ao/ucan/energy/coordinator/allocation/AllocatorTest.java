package ao.ucan.energy.coordinator.allocation;

import ao.ucan.energy.coordinator.model.CentralState;
import ao.ucan.energy.coordinator.model.NodeBalance;
import ao.ucan.energy.coordinator.model.NodeView;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AllocatorTest {
    private final Allocator allocator = new Allocator();

    private static NodeView node(String id, double surplus, double defP1, double defP3) {
        NodeBalance b = new NodeBalance(12, 0, 0, Map.of(1, 0.0, 2, 0.0, 3, 0.0), 0, 0,
                surplus, defP1 + defP3, Map.of(1, defP1, 2, 0.0, 3, defP3), 0, 0, 0, 0);
        return new NodeView(id, b, 1, 1, 0, true);
    }

    @Test
    void exemploDaSeccao9DoEnunciado() {
        // Residência A +5, Residência B -3, Escola +4, Centro de saúde -3 -> 9 kWh de excedente, 6 kWh de défice
        var r = allocator.allocate(1, List.of(
                node("residencia-a", 5, 0, 0), node("residencia-b", 0, 3, 0),
                node("escola", 4, 0, 0), node("centro-saude", 0, 3, 0)), null);
        assertEquals(9.0, r.totalSurplusKwh(), 1e-9);
        assertEquals(6.0, r.totalDeficitKwh(), 1e-9);
        assertEquals(0.0, r.unmetKwh(), 1e-9);
        assertEquals(6.0, r.transfers().stream().mapToDouble(Transfer::kwh).sum(), 1e-9);
    }

    @Test
    void insuficienciaServePrimeiroAPrioridade1EmTodaARede() {
        // 1,0 kWh disponível; P1 pedido = 0,8 (b) + 0,5 (c) = 1,3 -> cada um recebe 1,0/1,3 ≈ 76,9 % do seu P1; P3 de b fica a zero
        var r = allocator.allocate(1, List.of(
                node("a", 1.0, 0, 0), node("b", 0, 0.8, 0.5), node("c", 0, 0.5, 0)), null);
        assertEquals(0.185, r.unmetByNode().get("b").get(1), 1e-3);
        assertEquals(0.115, r.unmetByNode().get("c").get(1), 1e-3);
        assertEquals(0.5, r.unmetByNode().get("b").get(3), 1e-9);   // P3 só depois de P1 estar resolvido
        assertEquals(0.8, r.unmetKwh(), 1e-3);
    }

    @Test
    void empateNaMesmaPrioridadeDivideProporcionalmente() {
        // Dois nós com 1 kWh de P1 cada e apenas 1 kWh disponível: 50 % para cada, seja qual for o nome
        var r = allocator.allocate(1, List.of(
                node("fonte", 1.0, 0, 0), node("zz-ultimo", 0, 1.0, 0), node("aa-primeiro", 0, 1.0, 0)), null);
        assertEquals(0.5, r.unmetByNode().get("aa-primeiro").get(1), 1e-9);
        assertEquals(0.5, r.unmetByNode().get("zz-ultimo").get(1), 1e-9);
    }

    @Test
    void centralCobreAteAoLimiteDeFornecimento() {
        var central = new CentralState(0, 10, 20, 2, 1.0);   // tem 8 acima da reserva, mas o limite é 1 kWh
        var r = allocator.allocate(1, List.of(node("a", 0, 3, 0)), central);
        assertEquals(1.0, r.fromCentralKwh(), 1e-9);
        assertEquals(2.0, r.unmetKwh(), 1e-9);
    }
}
