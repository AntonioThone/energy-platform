package ao.ucan.energy.coordinator.state;

import ao.ucan.energy.coordinator.messaging.CentralEvent;
import ao.ucan.energy.coordinator.messaging.NodeEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Regras de aceitação de eventos do Coordinator, testadas sem Kafka nem Spring:
 * duplicados, atrasados/fora de ordem, indisponibilidade, recuperação, remoção e concorrência.
 */
class NetworkStateTest {

    private static final long TIMEOUT = 25_000, REMOVE = 120_000;
    private OperationLog oplog;
    private NetworkState state;

    @BeforeEach
    void setUp() {
        oplog = mock(OperationLog.class);
        state = new NetworkState(oplog);
    }

    private static NodeEvent node(String id, long seq) {
        NodeEvent e = mock(NodeEvent.class);
        when(e.nodeId()).thenReturn(id);
        when(e.seq()).thenReturn(seq);
        return e;
    }

    private static CentralEvent central(long seq) {
        CentralEvent e = mock(CentralEvent.class);
        when(e.seq()).thenReturn(seq);
        return e;
    }

    @Test
    void mesmoEventIdDuasVezesEDuplicado() {
        assertFalse(state.isDuplicate("evt-1"));
        assertTrue(state.isDuplicate("evt-1"));
        assertFalse(state.isDuplicate("evt-2"));
        assertEquals(1, state.stats().duplicates());
    }

    @Test
    void seqAntigoOuIgualEDescartadoSemAlterarEstado() {
        state.applyNode(node("node-a", 10));
        state.applyNode(node("node-a", 9));    // atrasado
        state.applyNode(node("node-a", 10));   // repetido
        assertEquals(10, state.allNodes().get(0).lastSeq());
        assertEquals(1, state.stats().accepted());
        assertEquals(2, state.stats().outOfOrder());
    }

    @Test
    void seqMaisRecenteEAceite() {
        state.applyNode(node("node-a", 10));
        state.applyNode(node("node-a", 11));
        assertEquals(11, state.allNodes().get(0).lastSeq());
        assertEquals(0, state.stats().outOfOrder());
    }

    @Test
    void semSnapshotFicaIndisponivelEComNovoSnapshotRecupera() {
        state.applyNode(node("node-a", 1));
        long later = System.currentTimeMillis() + TIMEOUT + 5_000;

        assertEquals(List.of("node-a"), state.markStaleOffline(later, TIMEOUT));
        assertTrue(state.onlineNodes().isEmpty());
        assertTrue(state.markStaleOffline(later, TIMEOUT).isEmpty(), "só muda de estado uma vez");

        state.applyNode(node("node-a", 2));
        assertEquals(1, state.onlineNodes().size());
        verify(oplog).add("Nó node-a RECUPERADO");
    }

    @Test
    void dentroDoTimeoutContinuaDisponivel() {
        state.applyNode(node("node-a", 1));
        assertTrue(state.markStaleOffline(System.currentTimeMillis() + TIMEOUT - 5_000, TIMEOUT).isEmpty());
        assertEquals(1, state.onlineNodes().size());
    }

    @Test
    void indisponivelHaMuitoTempoERemovido() {
        state.applyNode(node("node-a", 1));
        state.applyNode(node("node-b", 1));
        long now = System.currentTimeMillis();
        state.markStaleOffline(now + TIMEOUT + 1, TIMEOUT);

        assertEquals(List.of(), state.evictOffline(now + REMOVE - 1_000, REMOVE));
        List<String> removed = state.evictOffline(now + REMOVE + 1_000, REMOVE);
        assertEquals(2, removed.size());
        assertTrue(state.allNodes().isEmpty());
    }

    @Test
    void remocaoManualENovoRegistoPeloSnapshotSeguinte() {
        state.applyNode(node("node-c", 5));
        assertTrue(state.remove("node-c"));
        assertFalse(state.remove("node-c"));
        state.applyNode(node("node-c", 6));
        assertEquals(1, state.allNodes().size());
    }

    @Test
    void centralForaDeOrdemIndisponivelERecuperada() {
        state.applyCentral(central(5));
        state.applyCentral(central(4));
        assertEquals(1, state.stats().outOfOrder());

        long later = System.currentTimeMillis() + TIMEOUT + 5_000;
        assertTrue(state.markCentralOfflineIfStale(later, TIMEOUT));
        assertFalse(state.markCentralOfflineIfStale(later, TIMEOUT));
        assertNull(state.liveCentral(later, TIMEOUT), "Central indisponível não entra na alocação");

        state.applyCentral(central(6));
        assertTrue(state.centralView().online());
        verify(oplog).add("Central RECUPERADA");
    }

    @Test
    void eventosConcorrentesDoMesmoNoFicamComOSeqMaisAlto() throws Exception {
        int n = 2_000;
        List<NodeEvent> events = new ArrayList<>();
        for (long s = 1; s <= n; s++) events.add(node("node-a", s));
        Collections.shuffle(events);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        events.forEach(e -> pool.submit(() -> state.applyNode(e)));
        pool.shutdown();
        assertTrue(pool.awaitTermination(30, TimeUnit.SECONDS));

        assertEquals(n, state.allNodes().get(0).lastSeq(), "nunca regride para um seq antigo");
        assertEquals(n, state.stats().accepted() + state.stats().outOfOrder(), "nenhum evento perdido na contagem");
    }
}
