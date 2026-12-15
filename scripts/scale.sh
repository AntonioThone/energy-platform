#!/usr/bin/env bash
# Escalabilidade: acrescenta o node-c SEM alterar o código de nenhum serviço (só um bloco no Compose, com o perfil "scale").
docker compose --profile scale up -d node-c
echo "À espera do arranque..."; sleep 40
scripts/seed.sh http://localhost:8000/api/nodes/node-c escola
sleep 8
curl -s http://localhost:8000/api/coordinator/network | python3 -c "import json,sys; [print(' ', n['nodeId'], 'online' if n['online'] else 'offline') for n in json.load(sys.stdin)['nodes']]"
