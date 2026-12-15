#!/usr/bin/env bash
# Teste de mensagens duplicadas, atrasadas e inválidas, injectadas directamente no Kafka.
# Envia: (1) um evento do node-a com seq antigo -> fora de ordem; (2) o MESMO evento outra vez -> duplicado;
# (3) uma mensagem que não é JSON -> inválida. Resultado esperado: +1 em cada contador.
API=http://localhost:8000/api/coordinator
stats() { curl -s $API/network | python3 -c "import json,sys; s=json.load(sys.stdin)['stats']; print(f\"duplicados={s['duplicates']} fora_de_ordem={s['outOfOrder']} invalidas={s['invalid']}\")"; }

EID="teste-dup-$(date +%s)"
BAL='{"hourOfDay":0,"productionKwh":0,"consumptionKwh":0,"consumptionByPriority":{"1":0,"2":0,"3":0},"batteryChargedKwh":0,"batteryDischargedKwh":0,"surplusKwh":0,"deficitKwh":0,"deficitByPriority":{"1":0,"2":0,"3":0},"storedKwh":0,"storageCapacityKwh":0,"storageAvailableKwh":0,"storageRoomKwh":0}'
MSG="{\"eventId\":\"$EID\",\"eventType\":\"ENERGY_CONSUMPTION_UPDATED\",\"nodeId\":\"node-a\",\"seq\":1,\"tick\":1,\"occurredAt\":\"2026-01-01T00:00:00Z\",\"schemaVersion\":1,\"payload\":$BAL}"

echo "Antes:  $(stats)"
printf 'node-a|%s\nnode-a|%s\nnode-a|isto nao e json\n' "$MSG" "$MSG" | docker compose exec -T kafka \
  /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic energy.node.events \
  --property parse.key=true --property key.separator='|'
sleep 3
echo "Depois: $(stats)"
echo "Esperado: +1 duplicado, +1 fora de ordem, +1 inválida. O estado do node-a NÃO foi alterado."
