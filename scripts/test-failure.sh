#!/usr/bin/env bash
# Falha e recuperação de um Consumer Node (demonstração 10).
API=http://localhost:8000/api/coordinator
NODE=${1:-node-b}
logs() { curl -s $API/log | python3 -c "import json,sys; [print('  ', l) for l in json.load(sys.stdin) if '$NODE' in l and ('INDISP' in l or 'RECUPER' in l)][:3]"; }

echo "1) A parar $NODE..."; docker compose stop $NODE >/dev/null
echo "   À espera do timeout de detecção (15 s)..."; sleep 20; logs
echo "2) A reiniciar $NODE..."; docker compose start $NODE >/dev/null
sleep 30; logs
N=$(curl -s http://localhost:8000/api/nodes/$NODE/devices | python3 -c "import json,sys; print(len(json.load(sys.stdin)))")
echo "3) $NODE voltou com $N dispositivos (configuração persistida no H2, volume próprio)."
