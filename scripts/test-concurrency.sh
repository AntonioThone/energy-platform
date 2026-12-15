#!/usr/bin/env bash
# Concorrência: N pedidos simultâneos de criação no mesmo nó, enquanto o tick corre.
# Prova que o monitor do nó serializa as alterações: nenhum pedido se perde e o total bate certo.
B=http://localhost:8000/api/nodes/${2:-node-a}
N=${1:-40}
count() { curl -s $B/devices | python3 -c "import json,sys; print(len(json.load(sys.stdin)))"; }

BEFORE=$(count)
echo "Dispositivos antes: $BEFORE | a enviar $N pedidos em paralelo (20 de cada vez)..."
seq $N | xargs -P 20 -I{} curl -s -o /dev/null -w "%{http_code}\n" -X POST $B/devices \
  -H 'Content-Type: application/json' -d '{"name":"Carga teste {}","type":"CONSUMPTION","priority":3,"powerKw":0.01}' | sort | uniq -c
AFTER=$(count)
echo "Dispositivos depois: $AFTER (esperado: $((BEFORE + N)))"
[ "$AFTER" -eq $((BEFORE + N)) ] && echo "OK: nenhuma alteração perdida" || echo "FALHOU"

echo "A limpar os dispositivos de teste..."
curl -s $B/devices | python3 -c "import json,sys; [print(d['device']['id']) for d in json.load(sys.stdin) if d['device']['name'].startswith('Carga teste')]" \
  | xargs -P 10 -I{} curl -s -o /dev/null -X DELETE $B/devices/{}
echo "Dispositivos no fim: $(count)"
