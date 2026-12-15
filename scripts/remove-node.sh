#!/usr/bin/env bash
# Remover um Consumer Node da rede SEM alterar código: pára o contentor e retira-o da vista do Coordinator.
# Uso: scripts/remove-node.sh node-c
API=http://localhost:8000/api/coordinator
curl -sf -o /dev/null $API/network || { echo "ERRO: o stack não está a correr"; exit 1; }
NODE=${1:-node-c}
echo "1) A parar $NODE..."; docker compose --profile scale stop "$NODE" >/dev/null
echo "2) A remover $NODE da rede..."
curl -s -o /dev/null -w "   DELETE -> HTTP %{http_code}\n" -X DELETE $API/network/nodes/$NODE
sleep 6
echo "3) Nós na rede:"
curl -s $API/network | python3 -c "import json,sys; [print('  ', n['nodeId'], 'online' if n['online'] else 'offline') for n in json.load(sys.stdin)['nodes']]"
echo "Para voltar a acrescentar: docker compose --profile scale up -d $NODE"
