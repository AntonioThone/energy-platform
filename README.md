# Comunidade Energética — Plataforma Distribuída de Partilha de Energia

Projecto de frequência de **Sistemas Distribuídos e Paralelos II** (FEUCAN, 2026).
Simula uma comunidade de participantes que produzem, consomem e armazenam energia, coordenados por eventos Kafka.

**Stack:** Java 21 · Spring Boot 4.1 · Spring for Apache Kafka · Spring Data JPA + H2 (uma base por serviço) · Apache Kafka 3.9 (KRaft) · Angular · Nginx · Docker Compose.

---

## 1. Arquitectura

```mermaid
flowchart LR
  UI[Angular SPA] -->|HTTP| GW[Nginx gateway :8000]
  GW -->|"/api/nodes/{id}"| NA[Consumer Node A]
  GW -->|"/api/nodes/{id}"| NB[Consumer Node B]
  GW -->|/api/coordinator| CO[Coordinator]
  GW -->|/api/central| CE[Production & Reserve Central]
  NA & NB & CE -->|energy.node.events| K[(Apache Kafka)]
  K -->|energy.node.events| CO
  CO -->|"energy.allocations · energy.system"| K
  K -->|energy.allocations| NA & NB & CE
  NA --- DA[(H2 node-a)]
  NB --- DB[(H2 node-b)]
```

| Componente | Responsabilidade | Estado |
|---|---|---|
| **Consumer Node** (N instâncias, mesma imagem) | CRUD de dispositivos; relógio simulado; balanço local (kW→kWh, perfis, baterias); publica o estado; aplica as alocações que lhe são dirigidas | H2 em ficheiro, num volume por nó |
| **Coordinator** | Recolhe os estados; deduplica; descarta eventos atrasados; detecta nós indisponíveis; calcula a alocação; regista as operações | Em memória, reconstruído a partir dos snapshots |
| **Production & Reserve Central** | Produção e reserva central; fornece quando os excedentes não chegam, dentro do limite de fornecimento e acima da reserva mínima | Em memória, com configuração por variáveis de ambiente e alterável em runtime |
| **Gateway Nginx** | Serve o Angular e encaminha `/api/*`; um nó novo fica acessível sem alterar a configuração (DNS do Docker) | — |
| **Kafka** | Transporte assíncrono de todos os eventos entre os componentes | Tópicos explícitos, 3 partições |

Os serviços **não partilham código nem base de dados**: partilham apenas o **contrato** das mensagens, copiado em cada serviço.

## 2. Implantação

```mermaid
flowchart TB
  subgraph Host["Docker host (docker compose)"]
    GW["gateway · nginx:alpine · :8000"]
    K["kafka · apache/kafka:3.9.0 · :9092"]
    I["kafka-init (cria os tópicos e termina)"]
    CO["coordinator · :8080"]
    CE["central"]
    NA["node-a"] --- VA[("volume node-a-data")]
    NB["node-b"] --- VB[("volume node-b-data")]
    NC["node-c (perfil scale)"] --- VC[("volume node-c-data")]
  end
  I --> K
  GW --> CO & CE & NA & NB & NC
  CO & CE & NA & NB & NC <--> K
```

- Uma imagem por componente. A identidade e os parâmetros vêm de variáveis de ambiente (`NODE_ID`, `SERVER_PORT`, `KAFKA_BOOTSTRAP`, `TICK_MS`, `NODE_TIMEOUT_MS`, `CENTRAL_*`).
- O Kafka usa dois listeners: `kafka:19092` dentro da rede Docker e `localhost:9092` a partir do host.
- Cada JVM está limitada a `-Xmx256m`; o Kafka tem um heap de 512 MB. O sistema completo corre num portátil com 8 GB.

## 3. Modelo de domínio

```mermaid
classDiagram
  class Device {
    id; name; type: DeviceType
    enabled (interruptor); health: OK|FAULT
    priority 1..3; powerKw
    startHour; endHour; dutyCycle
    productionProfile: SOLAR|CONSTANT|WINDOW
    capacityKwh; storedKwh; minReserveKwh
    maxChargeKw; maxDischargeKw
  }
  class DeviceStatus {
    <<derivado, nunca guardado>>
    LIGADO DESLIGADO ACTIVO INACTIVO DISPONIVEL INDISPONIVEL
  }
  class NodeBalance {
    productionKwh; consumptionKwh
    surplusKwh; deficitKwh; deficitByPriority
    storedKwh; storageAvailableKwh; storageRoomKwh
  }
  class AllocationResult { round; transfers; unmetByNode; fromCentralKwh; unmetKwh }
  class Transfer { from; to; kwh; kind: SURPLUS|BATTERY|CENTRAL|CHARGE; priority }
  class NodeAllocation { round; nodeId; receivedKwh; batteryDischargeKwh; batteryChargeKwh; unmetByPriority }
  class CentralState { productionKwh; storedKwh; minReserveKwh; supplyLimitKwh }
  Device --> DeviceStatus : DeviceRules.status(hora)
  Device "*" --> NodeBalance : BalanceCalculator
  NodeBalance "*" --> AllocationResult : Allocator
  CentralState --> AllocationResult
  AllocationResult "1" --> "*" Transfer
  AllocationResult --> NodeAllocation : por participante
```

## 4. Sequência de comunicação

**Ciclo normal (a cada tick: 5 s reais = 1 h simulada)**

```mermaid
sequenceDiagram
  autonumber
  participant B as node-b (défice)
  participant A as node-a (excedente)
  participant R as Central
  participant K as Kafka
  participant C as Coordinator
  B->>B: BalanceCalculator: perfis, kW→kWh, bateria local
  B->>K: ENERGY_DEFICIT_DETECTED / REQUEST_CREATED (key=node-b)
  A->>K: ENERGY_SURPLUS_DETECTED / OFFER_CREATED (key=node-a)
  R->>K: ENERGY_STORAGE_UPDATED (key=central)
  K->>C: energy.node.events (3 partições, 3 threads)
  C->>C: dedup eventId · descarta seq antigo · actualiza a vista
  C->>C: ronda: detecção de falhas + Allocator (P1→P2→P3)
  C->>K: ENERGY_ALLOCATION_PROPOSED (key = destinatário)
  K->>A: proposta: descarregar X kWh da bateria
  A->>K: ENERGY_ALLOCATION_CONFIRMED (valor aplicado)
  K->>R: proposta: fornecer Y kWh
  R->>K: ENERGY_ALLOCATION_CONFIRMED (fornecido ≤ limite)
```

**Falha e recuperação de um nó**

```mermaid
sequenceDiagram
  participant B as node-b
  participant K as Kafka
  participant C as Coordinator
  B--xK: deixa de publicar (crash ou paragem)
  C->>C: sem snapshot há mais de 15 s → offline
  C->>K: ENERGY_NODE_UNAVAILABLE (energy.system)
  C->>C: as rondas seguintes excluem o node-b
  B->>B: reinício: lê os dispositivos do H2; o seq continua a crescer
  B->>K: snapshot completo
  K->>C: aceite → "Nó node-b RECUPERADO" → volta à alocação
```

## 5. Contratos Kafka

### Tópicos

| Tópico | Partições | Chave | Produtores | Consumidores |
|---|---|---|---|---|
| `energy.node.events` | 3 | `nodeId` (ou `central`) | Consumer Nodes, Central | Coordinator (group `coordinator`, 3 threads) |
| `energy.allocations` | 3 | nó destinatário | Coordinator (PROPOSED), nós e Central (CONFIRMED) | cada nó (group `node-<id>`), Central (group `central`) |
| `energy.system` | 3 | `nodeId` | Coordinator | auditoria (consola, Kafka UI) |

Os tópicos são criados explicitamente pelo `kafka-init` (`auto.create.topics.enable=false`).
**Porquê a chave `nodeId`:** todos os eventos de um nó vão para a mesma partição, e por isso ficam **ordenados por nó**. O Kafka só garante ordem dentro de uma partição.

### Envelope (comum a todos os eventos)

```json
{
  "eventId": "6f1c…-uuid",          // identificador único → deduplicação
  "eventType": "ENERGY_DEFICIT_DETECTED",
  "nodeId": "node-b",                // emissor
  "seq": 1797301234567,              // monotónico por emissor; começa no relógio do arranque
  "tick": 42,                        // intervalo simulado
  "occurredAt": "2026-12-15T03:21:20Z",
  "schemaVersion": 1,
  "payload": { }
}
```

### Eventos

| Evento | Tópico | Emissor → quando | Payload |
|---|---|---|---|
| `ENERGY_PRODUCTION_UPDATED` | node.events | Nó → alteração de um dispositivo de produção | `NodeBalance` |
| `ENERGY_CONSUMPTION_UPDATED` | node.events | Nó → alteração de um dispositivo de consumo, ou tick equilibrado | `NodeBalance` |
| `ENERGY_STORAGE_UPDATED` | node.events | Nó → alteração de uma bateria · Central → a cada tick | `NodeBalance` / `CentralState` |
| `ENERGY_SURPLUS_DETECTED` | node.events | Nó → tick em que **passa** a ter excedente | `NodeBalance` |
| `ENERGY_DEFICIT_DETECTED` | node.events | Nó → tick em que **passa** a ter défice | `NodeBalance` |
| `ENERGY_OFFER_CREATED` | node.events | Nó → ticks seguintes em que o excedente se mantém (oferta) | `NodeBalance` |
| `ENERGY_REQUEST_CREATED` | node.events | Nó → ticks seguintes em que o défice se mantém (pedido) | `NodeBalance` |
| `ENERGY_ALLOCATION_PROPOSED` | allocations | Coordinator → em cada ronda, um por participante | `NodeAllocation` |
| `ENERGY_ALLOCATION_CONFIRMED` | allocations | Nó ou Central → depois de aplicar | `AllocationConfirmation` / `CentralConfirmation` |
| `ENERGY_NODE_UNAVAILABLE` | system | Coordinator → nó sem snapshot há mais de `NODE_TIMEOUT_MS` | `{ "nodeId": "…" }` |

**Event-carried state transfer:** os eventos de estado levam **sempre o balanço completo** do nó. Se um evento se perder, o seguinte repõe o estado, e o snapshot periódico funciona também como heartbeat.

### Regras de processamento

| Situação | Tratamento | Onde |
|---|---|---|
| Entrega | Producers com `acks=all` e `enable.idempotence=true`; o offset é confirmado **depois** de processar (`ack-mode=record`) → *at-least-once* | `application.properties` |
| **Duplicado** | O `eventId` já visto (janela dos últimos 10 000) é ignorado e contado | `NetworkState.isDuplicate`, `AllocationListener` |
| **Atrasado / fora de ordem** | `seq ≤ último seq aceite do nó` → descartado (`ConcurrentHashMap.compute`, atómico por nó) | `NetworkState.applyNode` |
| **Inválido** | JSON mal formado, campos em falta ou sem `eventId`/`nodeId` → descartado e contado, sem parar o consumidor | `NodeEventListener` |
| Payloads diferentes no mesmo tópico | Lê primeiro só o cabeçalho (`EventHeader`) e depois o payload tipado conforme `eventType`/`nodeId` | listeners |
| Reinício do Coordinator | `auto-offset-reset=latest`; o estado reconstrói-se em 1 tick a partir dos snapshots | — |
| Kafka indisponível | `max.block.ms=2000`: o nó continua a funcionar e o snapshot seguinte volta a levar o estado completo | `SnapshotPublisher` |

## 6. Regras de negócio

- **Potência ≠ energia.** Energia (kWh) = potência (kW) × ciclo de trabalho × horas do tick. Um dispositivo ligado mas fora do perfil consome 0 kWh.
- **Estado guardado vs derivado.** Guarda-se só o que o utilizador define: `enabled` (interruptor) e `health` (avaria). O estado mostrado é calculado a cada tick:

| Estado | Consumo | Produção |
|---|---|---|
| ACTIVO | ligado e dentro do perfil | a produzir agora |
| LIGADO | ligado, fora do perfil | — |
| DESLIGADO / INACTIVO | interruptor desligado | desactivado pelo utilizador |
| DISPONÍVEL | — | pronto, sem produzir (painel à noite) |
| INDISPONÍVEL | avaria: nunca conta | avaria: nunca conta |

  Um défice **não muda o estado** de nenhum dispositivo: a energia não satisfeita é um resultado da alocação, por nó e por prioridade.
- **Balanço local (por nó):** a produção cobre o consumo → o excedente carrega as baterias locais (até à capacidade e ao limite de carga) → o défice descarrega as baterias locais (só acima da reserva mínima e dentro do limite de descarga) → o défice restante fica nas **prioridades mais baixas**.
- **Alocação (Coordinator, função pura `Allocator`):**
  1. Fontes, por ordem: excedentes dos nós → baterias dos nós acima da reserva → Central (`min(limite de fornecimento, produção + reserva acima do mínimo)`).
  2. Os défices são servidos por prioridade **em toda a rede**: primeiro todos os P1, depois P2, depois P3. Dentro da mesma prioridade, se a energia não chega para todos, cada nó recebe a **mesma percentagem** do seu défice (nenhum nó é favorecido pelo nome).
  3. O que sobra é **energia não satisfeita**, indicada por nó e por prioridade.
  4. O excedente que ainda sobra carrega as baterias de outros nós.
  5. A ordem é determinística (nós ordenados por id): o mesmo estado produz sempre a mesma alocação.

## 7. Decisões técnicas

| # | Decisão | Alternativa rejeitada e porquê |
|---|---|---|
| D1 | Relógio simulado: 1 tick = 1 h a cada 5 s (configurável) | Tempo real: um dia de produção solar não se demonstra em minutos |
| D2 | Snapshot completo a cada tick e após cada alteração | Eventos delta: uma perda deixava o estado inconsistente |
| D3 | Envelope com `eventId` + `seq` + chave `nodeId` | Sem `seq` não há forma de detectar eventos atrasados |
| D4 | O snapshot serve de heartbeat (timeout de 3 ticks) | Um tópico de heartbeat separado seria um mecanismo a mais sem ganho |
| D5 | Estado do dispositivo derivado de `enabled` + `health` + perfil | Guardar "activo" manualmente contradiz a regra da potência nominal |
| D6 | Prioridade por dispositivo (1–3); o corte faz-se por prioridade em toda a rede | Prioridade por nó: menos granular |
| D7 | A Central publica o estado como um participante e confirma o que realmente fornece | Pedido/resposta síncrono: acoplamento e bloqueio |
| D8 | Ingestão concorrente (3 partições/threads) e decisão num ciclo único sobre um snapshot | Alocar em cada evento: condições de corrida e resultados instáveis |
| D9 | PROPOSED → CONFIRMED sem bloquear: o que não for aplicado é recalculado na ronda seguinte | Commit em duas fases: complexo e bloqueante para um benefício pequeno |
| D10 | Um monitor por nó (`synchronized`): tick, API e alocações serializados | Sem sincronização: perdas de actualização na bateria |
| D11 | Justiça dentro da mesma prioridade: divisão proporcional ao défice quando a energia não chega | Ordem fixa por nome: favorecia sempre o mesmo nó |

Outras escolhas:
- **Sem Eureka nem API Gateway Spring:** a comunicação entre serviços é por Kafka, que já desacopla produtores e consumidores, e a UI usa o Nginx.
- **H2 em vez de MongoDB:** cumpre "uma base por serviço" sem mais contentores; com 8 GB de RAM, isso conta.
- **`spring-kafka` directo em vez de Spring Cloud Stream:** dá controlo explícito sobre chaves, offsets e ack.

**Teorema CAP:** o sistema privilegia **disponibilidade e tolerância a partições (AP)**. A vista do Coordinator é eventualmente consistente e converge em 1 tick. A consistência só é "paga" na confirmação das alocações.

## 8. Concorrência, sincronização e tolerância a falhas

- **Concorrência:** 3 threads de consumo no Coordinator, uma por partição. Os nós processam a API, o tick e as alocações em threads diferentes.
- **Sincronização:** `ConcurrentHashMap.compute` por nó (seq atómico); um monitor por nó (D10); a ronda de alocação corre numa só thread (D8).
- **Falhas tratadas:**
  - nó em baixo → detectado e excluído da alocação, e reintegrado quando volta;
  - Coordinator reiniciado → estado reconstruído em 1 tick;
  - Kafka em baixo → os nós continuam autónomos;
  - mensagens duplicadas, atrasadas ou inválidas → descartadas e contadas.

## 9. Execução

**Requisitos:** Docker com Compose v2, Java 21, Node.js LTS e Angular CLI.

```bash
# 1. compilar os serviços e o frontend
for s in consumer-node coordinator central; do (cd $s && ./mvnw -q -DskipTests clean package); done
(cd frontend && npm install && ng build)

# 2. arrancar tudo
docker compose up -d --build

# 3. dispositivos de exemplo (as bases começam vazias)
scripts/seed.sh http://localhost:8000/api/nodes/node-a residencia
scripts/seed.sh http://localhost:8000/api/nodes/node-b escola

# 4. abrir a interface
xdg-open http://localhost:8000
```

**API (através do gateway, `http://localhost:8000/api`)**

| Serviço | Endpoints |
|---|---|
| Nó | `GET/POST /nodes/{id}/devices` · `GET/PUT/DELETE /nodes/{id}/devices/{devId}` · `POST /nodes/{id}/devices/{devId}/enable\|disable\|fault\|repair` · `GET /nodes/{id}/node` |
| Coordinator | `GET /coordinator/network` · `GET /coordinator/log` |
| Central | `GET /central/central` · `PUT /central/central/config` |

## 10. Testes

| Tipo | Como correr | Resultado obtido |
|---|---|---|
| Unitários: balanço | `cd consumer-node && ./mvnw test -Dtest=BalanceCalculatorTest` | perfil fora de horas = 0 kWh; reserva mínima respeitada; défice na prioridade mais baixa; avaria não conta |
| Unitários: alocação | `cd coordinator && ./mvnw test -Dtest=AllocatorTest` | **exemplo da secção 9 do enunciado** (+9 / −6 → tudo satisfeito); P1 servido primeiro em toda a rede; limite da Central |
| Duplicados, atrasados, inválidos | `scripts/test-duplicate.sh` | +1 duplicado, +1 fora de ordem, +1 inválida; estado inalterado |
| Concorrência | `scripts/test-concurrency.sh 40` | 40 pedidos paralelos → 40 × 201, nenhuma alteração perdida |
| Falha e recuperação | `scripts/test-failure.sh node-b` | indisponível em cerca de 15 s; recuperado com os dispositivos persistidos |
| Escala / carga | `scripts/scale.sh` | node-c entra sem alterar código; 3 nós online |
| **Carga** | `scripts/test-load.sh 200 50` | 10 000 eventos de 200 nós sintéticos, todos processados em 8,8 s: ~1 140 eventos/s (≈ 5 700 nós a 1 evento/5 s), CPU 73 %, memória estável (~275 MB) |

## 11. Guião das demonstrações obrigatórias

| # | Demonstração | Como |
|---|---|---|
| 1 | Rede com 2 nós, Coordinator e Central | `docker compose up -d` → separador **Rede** |
| 2 | Adicionar consumo → balanço actualizado | **Dispositivos** → node-b → *Adicionar*: ar condicionado 1,5 kW, 8h–20h, P2 → o consumo e o défice sobem |
| 3 | Adicionar produção → oferta actualizada | node-b → gerador 2 kW, perfil constante → o défice desce ou surge excedente |
| 4 | Adicionar bateria → capacidade actualizada | node-b → bateria 10 kWh, armazenada 5, reserva 2, 3/3 kW → aparece em *Armazenamento* |
| 5 | Remover ou desactivar → reavaliação | *Desligar* / *Avaria* / *Remover* → o balanço muda no tick seguinte |
| 6 | Excedentes e défices | **Rede** de dia: node-a com saldo +, node-b com saldo − |
| 7 | Distribuir energia | Tabela **Alocação**: node-a → node-b por prioridade |
| 8 | Pedir energia à Central | De noite (18h–6h), ou desactivando o painel do node-a → linhas com fonte "Central" |
| 9 | Insuficiência e prioridades | *Alterar configuração* da Central → limite 0,3 kW → "Energia não satisfeita" > 0, primeiro em P3. Repor 3 kW. |
| 10 | Interromper um nó | `scripts/test-failure.sh node-b` ou `docker compose stop node-b` → "Indisponível" na UI → `start` → "RECUPERADO" |

## 12. Onde alterar (modificações pedidas na avaliação)

| Pedido | Ficheiro |
|---|---|
| Novo atributo de dispositivo | `Device`, `DeviceRequest`, `DeviceService.apply`, formulário em `devices-page.ts` |
| Mudar a regra de alocação (ex.: Central antes das baterias) | ordem das fontes em `Allocator.allocate` |
| Mudar o critério de prioridade | ciclo `for (p = 1..3)` em `Allocator` e em `BalanceCalculator` |
| Tratamento de duplicados | `NetworkState.isDuplicate` · `AllocationListener` |
| Tempo de detecção de falha / duração do tick | `NODE_TIMEOUT_MS` · `TICK_MS` (variáveis de ambiente) |
| Perfis de produção | `DeviceRules.productionKwh` |

## 13. Limitações conhecidas

- O Coordinator é uma só instância (sem eleição de líder). Tolera reinícios, mas não tem redundância activa.
- A janela de deduplicação está em memória; depois de um reinício, um duplicado antigo cai na regra do `seq`.
- A Central guarda o estado em memória: um reinício repõe a reserva configurada.
- Não há dead-letter topic: as mensagens inválidas são descartadas e contadas.
- O Kafka tem um só broker (factor de replicação 1), o que é adequado à demonstração.
- Não há autenticação.
- As transferências são **lógicas**, como o enunciado admite: não garantem que a rede eléctrica real permita a transferência.

## 14. Utilização de Inteligência Artificial

**Ferramenta:** Claude (Anthropic), usado em conversa durante o desenvolvimento.

**Partes produzidas com auxílio da IA:**
- análise do enunciado e plano de execução por fases;
- proposta de arquitectura e das decisões D1–D10;
- código dos três serviços Spring Boot, da interface Angular, dos Dockerfiles, do Docker Compose, do Nginx e dos scripts de teste;
- este README.

**Trabalho do estudante:**
- configuração e preparação do ambiente (Ubuntu, Docker, Java 21, Node.js);
- execução, validação e testes de cada fase;
- diagnóstico de problemas a partir dos logs (ex.: o erro do Jackson 3 `FAIL_ON_NULL_FOR_PRIMITIVES`, que levou a usar `Double` no `DeviceRequest`);
- revisão do código e das decisões.

O estudante assume a responsabilidade pela solução e por explicar e modificar qualquer parte dela.
