#!/usr/bin/env bash
# Regressão completa — corre tudo de ponta a ponta e mostra um resumo.
# Uso: ./scripts/regression.sh          (≈ 3 min)
#      ./scripts/regression.sh --full   (inclui teste de carga)
# Pré-requisito: stack em pé com node-c  (docker compose --profile scale up -d)
cd "$(dirname "$0")/.." || exit 1
G=localhost:8000
LOG=/tmp/regression; mkdir -p $LOG
PASS=0; FAIL=0; RES=()

ok(){ RES+=("✅ $1"); PASS=$((PASS+1)); }
ko(){ RES+=("❌ $1  (ver $LOG)"); FAIL=$((FAIL+1)); }
step(){ local n="$1"; shift; echo; echo "══ $n"; if "$@"; then ok "$n"; else ko "$n"; fi; }
json(){ curl -s --max-time 5 "$G$1"; }

# ---------- 1. Testes unitários ----------
unit(){ (cd "$1" && ./mvnw -q test > "$LOG/unit-$1.log" 2>&1); }
for s in consumer-node coordinator central; do step "Testes unitários $s" unit $s; done

# ---------- 2. Gateway e isolamento ----------
gw(){ [ "$(curl -s -o /dev/null -w '%{http_code}' $G/)" = 200 ] && \
      [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 3 localhost:8080/ || true)" = 000 ]; }
step "Gateway :8000 responde e :8080 fechado" gw

# ---------- 3. Nós online e relógio comum (B0) ----------
clock(){
  local x; for x in node-a node-b node-c; do json /api/nodes/$x/node; echo; done > $LOG/clock.json
  python3 - $LOG/clock.json <<'PY'
import json,sys
hs=[json.loads(l)['hourOfDay'] for l in open(sys.argv[1]) if l.strip()]
print("horas:",hs); sys.exit(0 if len(hs)==3 and max(hs)-min(hs)<=1 else 1)
PY
}
step "3 nós respondem e partilham a mesma hora (B0)" clock

# ---------- 4. Confirmações (B2) ----------
conf(){
  sleep 20
  json /api/coordinator/network > $LOG/network.json
  python3 - $LOG/network.json <<'PY'
import json,sys,re
c=json.load(open(sys.argv[1])).get('confirmations',{})
print(c)
# contadores são cumulativos desde o arranque (inclui restarts/testes de falha):
# critério = última ronda totalmente confirmada e divergências < 1 %
m=re.search(r'(\d+)/(\d+) confirmadas', c.get('lastRound',''))
tot=c.get('confirmed',0)+c.get('divergences',0)+c.get('missing',0)
ok = m and m.group(1)==m.group(2) and tot>0 and c.get('divergences',0)/tot < 0.01
sys.exit(0 if ok else 1)
PY
}
step "Confirmações: última ronda n/n e divergências < 1% (B2)" conf

# ---------- 5. Scripts existentes ----------
run(){ local f=$1; shift; bash "scripts/$f" "$@" > "$LOG/$f.log" 2>&1; local r=$?; tail -n 4 "$LOG/$f.log"; return $r; }
step "Duplicados (test-duplicate.sh)"     run test-duplicate.sh
step "Concorrência (test-concurrency.sh)" run test-concurrency.sh
[ "$1" = "--full" ] && step "Carga (test-load.sh)" run test-load.sh

# ---------- 6. Falha e recuperação de um nó ----------
failure(){
  local t0 t1 down=0 up=0 i
  t0=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  docker compose stop node-b >/dev/null 2>&1
  for i in $(seq 1 12); do sleep 5
    down=$(docker compose logs --since "$t0" coordinator 2>&1 | grep node-b | grep -ciE "indispon|offline")
    [ "$down" -ge 1 ] && break; done
  docker compose logs --since "$t0" coordinator 2>&1 | grep node-b | grep -iE "indispon|offline" | tail -n 2
  t1=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  docker compose start node-b >/dev/null 2>&1
  for i in $(seq 1 12); do sleep 5
    up=$(docker compose logs --since "$t1" coordinator 2>&1 | grep node-b | grep -ciE "recuper|online")
    [ "$up" -ge 1 ] && break; done
  docker compose logs --since "$t1" coordinator 2>&1 | grep node-b | grep -iE "recuper|online" | tail -n 2
  echo "indisponível=$down recuperado=$up"; [ "$down" -ge 1 ] && [ "$up" -ge 1 ]
}
step "Falha do node-b detectada e recuperada" failure

# ---------- 7. Central persiste na BD ----------
central(){
  local before after
  before=$(json /api/central/central | python3 -c "import json,sys;print(json.load(sys.stdin)['supplyLimitKwh'])")
  docker compose restart central >/dev/null 2>&1; sleep 30
  after=$(json /api/central/central | python3 -c "import json,sys;print(json.load(sys.stdin)['supplyLimitKwh'])")
  echo "supplyLimitKwh antes=$before depois=$after"
  docker compose logs --since 40s central 2>&1 | grep -q "RECUPERADO" && [ "$before" = "$after" ]
}
step "Central recupera estado da BD após restart" central

# ---------- 8. Remoção de nó (B5) ----------
rm_node(){ [ "$(curl -s -o /dev/null -w '%{http_code}' -X DELETE $G/api/coordinator/network/nodes/node-c)" = 204 ]; }
step "Remover node-c do coordenador (DELETE 204)" rm_node

# ---------- Resumo ----------
echo; echo "════════ RESUMO ════════"
printf '%s\n' "${RES[@]}"
echo "────────────────────────"; echo "$PASS OK · $FAIL FALHAS · logs em $LOG"
[ $FAIL -eq 0 ]
