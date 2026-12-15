package ao.ucan.energy.coordinator.state;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** Registo das operações (requisito: "Registar as operações"). Guarda as últimas 200 entradas. */
@Slf4j
@Component
public class OperationLog {
    private final Deque<String> entries = new ArrayDeque<>();

    public synchronized void add(String msg) {
        entries.addFirst(LocalTime.now().truncatedTo(ChronoUnit.SECONDS) + " " + msg);
        if (entries.size() > 200) entries.removeLast();
        log.info(msg);
    }

    public synchronized List<String> recent() { return List.copyOf(entries); }
}
