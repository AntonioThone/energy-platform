#!/usr/bin/env bash
# Uso: scripts/seed.sh <url-do-nó> <residencia|escola>
# Ex.: scripts/seed.sh http://localhost:8081 residencia
B=${1:-http://localhost:8081}; P=${2:-residencia}
post() { curl -s -o /dev/null -w "%{http_code} " -X POST "$B/devices" -H 'Content-Type: application/json' -d "$1"; echo "$1" | cut -c1-60; }

if [ "$P" = "residencia" ]; then   # tende a ter EXCEDENTE de dia
  post '{"name":"Frigorífico","type":"CONSUMPTION","priority":1,"powerKw":0.2}'
  post '{"name":"Televisor","type":"CONSUMPTION","priority":3,"powerKw":0.1,"startHour":18,"endHour":23}'
  post '{"name":"Painel solar","type":"PRODUCTION","powerKw":4,"productionProfile":"SOLAR"}'
  post '{"name":"Bateria","type":"STORAGE","capacityKwh":5,"storedKwh":2,"minReserveKwh":1,"maxChargeKw":2,"maxDischargeKw":2}'
else                               # tende a ter DÉFICE
  post '{"name":"Iluminação","type":"CONSUMPTION","priority":1,"powerKw":1.0}'
  post '{"name":"Computadores","type":"CONSUMPTION","priority":2,"powerKw":1.5,"startHour":8,"endHour":17}'
  post '{"name":"Ar condicionado","type":"CONSUMPTION","priority":3,"powerKw":1.5,"startHour":12,"endHour":18}'
  post '{"name":"Painel solar","type":"PRODUCTION","powerKw":1,"productionProfile":"SOLAR"}'
fi
