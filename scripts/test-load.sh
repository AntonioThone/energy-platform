#!/usr/bin/env bash
# Teste de CARGA do Coordinator: injecta NODES x PER eventos sintéticos (nós load-000..) em energy.node.events
# e mede o débito de processamento (eventos/s) até o contador de eventos aceites os absorver todos.
# Uso: scripts/test-load.sh [NODES=200] [PER=50]   -> 10 000 eventos por omissão
API=http://localhost:8000/api/coordinator
curl -sf -o /dev/null $API/network || { echo "ERRO: o stack não está a correr (docker compose up -d)"; exit 1; }
NODES=${1:-200}; PER=${2:-50}; N=$((NODES * PER))
acc() { curl -s $API/network | python3 -c "import json,sys; print(json.load(sys.stdin)['stats']['accepted'])"; }

echo "A gerar $N eventos ($NODES nós sintéticos x $PER eventos, seq crescente por nó)..."
python3 - "$NODES" "$PER" > /tmp/load-events.txt <<'PY'
import json, sys, time, uuid
nodes, per = int(sys.argv[1]), int(sys.argv[2])
zero = {"1": 0.0, "2": 0.0, "3": 0.0}
bal = {"hourOfDay": 0, "productionKwh": 0.0, "consumptionKwh": 0.0, "consumptionByPriority": zero,
       "batteryChargedKwh": 0.0, "batteryDischargedKwh": 0.0, "surplusKwh": 0.0, "deficitKwh": 0.0,
       "deficitByPriority": zero, "storedKwh": 0.0, "storageCapacityKwh": 0.0,
       "storageAvailableKwh": 0.0, "storageRoomKwh": 0.0}
base = int(time.time() * 1000)
for s in range(per):
    for n in range(nodes):
        nid = f"load-{n:03d}"
        env = {"eventId": str(uuid.uuid4()), "eventType": "ENERGY_CONSUMPTION_UPDATED", "nodeId": nid,
               "seq": base + s, "tick": s, "occurredAt": "2026-12-15T00:00:00Z", "schemaVersion": 1, "payload": bal}
        print(f"{nid}|{json.dumps(env, separators=(',', ':'))}")
PY
echo "Ficheiro: $(wc -l < /tmp/load-events.txt) linhas, $(du -h /tmp/load-events.txt | cut -f1)"

BEFORE=$(acc); T0=$(date +%s.%N)
docker compose exec -T kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 \
  --topic energy.node.events --property parse.key=true --property key.separator='|' \
  --producer-property linger.ms=20 --producer-property batch.size=65536 < /tmp/load-events.txt
T1=$(date +%s.%N)
echo "Injecção concluída. À espera que o Coordinator processe tudo..."
for i in $(seq 1 240); do
  D=$(( $(acc) - BEFORE ))
  [ "$D" -ge "$N" ] && break
  sleep 0.5
done
T2=$(date +%s.%N)

python3 - "$N" "$D" "$T0" "$T1" "$T2" <<'PY'
import sys
n, d, t0, t1, t2 = int(sys.argv[1]), int(sys.argv[2]), *map(float, sys.argv[3:])
print(f"\nEventos injectados ......... {n}")
print(f"Eventos aceites ............ {d}   ({'todos' if d >= n else 'INCOMPLETO'})")
print(f"Tempo de injecção .......... {t1 - t0:.2f} s")
print(f"Tempo total até processar .. {t2 - t0:.2f} s")
print(f"Débito do Coordinator ...... {d / (t2 - t0):.0f} eventos/s")
PY
echo; docker stats --no-stream --format "Recursos do Coordinator: CPU {{.CPUPerc}} | memória {{.MemUsage}}" energy-platform-coordinator-1
echo
echo "Nota: os $NODES nós sintéticos aparecem na interface e passam a 'Indisponível' ao fim de 15 s."
echo "Limpeza: docker compose restart coordinator  (o estado reconstrói-se em ~5 s a partir dos nós reais)"
