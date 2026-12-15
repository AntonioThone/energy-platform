# Comunidade Energética — Plataforma Distribuída de Partilha de Energia

Projecto de frequência de **Sistemas Distribuídos e Paralelos II** (FEUCAN, 2026).
Simula uma comunidade de participantes que produzem, consomem e armazenam energia, coordenados por eventos Apache Kafka.

**Stack:** Java 21 · Spring Boot 4.1 · Spring for Apache Kafka · Spring Data JPA + H2 (uma base por serviço com estado) · Apache Kafka 3.9 (KRaft) · Angular · Nginx · Docker Compose.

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
  K -->|"energy.allocations (confirmações)"| CO
  NA --- DA[(H2 node-a)]
  NB --- DB[(H2 node-b)]
  CE --- DC[(H2 central)]
```

| Componente | Responsabilidade | Estado |
|---|---|---|
| **Consumer Node** (N instâncias, mesma imagem) | CRUD de dispositivos; balanço local (kW→kWh, perfis, baterias); publica o estado; aplica e confirma as alocações que lhe são dirigidas | H2 próprio, num volume por nó |
| **Coordinator** | Recolhe estados; deduplica; descarta eventos atrasados; detecta e remove participantes indisponíveis; calcula a alocação; verifica as confirmações; regista operações | Em memória, **por desenho**: estado derivado, reconstruído a partir dos snapshots |
| **Production & Reserve Central** | Produção e reserva central; fornece quando os excedentes não chegam, dentro do limite de fornecimento e acima da reserva mínima | H2 próprio, num volume: configuração e energia armazenada sobrevivem a reinícios |
| **Gateway Nginx** | Único ponto de entrada HTTP; serve o Angular e encaminha `/api/*`; um nó novo fica acessível sem alterar a configuração (DNS do Docker) | — |
| **Kafka** | Transporte assíncrono de todos os eventos | Tópicos explícitos, 3 partições |

Os serviços **não partilham código nem base de dados**: partilham apenas o **contrato** das mensagens, copiado em cada serviço. Nenhum serviço chama outro por HTTP.

## 2. Implantação

```mermaid
flowchart TB
  subgraph Host["Docker host (docker compose)"]
    GW["gateway · build Angular + nginx · :8000"]
    K["kafka · apache/kafka:3.9.0 · :9092"]
    I["kafka-init (cria os tópicos e termina)"]
    CO["coordinator"]
    CE["central"] --- VCE[("volume central-data")]
    NA["node-a"] --- VA[("volume node-a-data")]
    NB["node-b"] --- VB[("volume node-b-data")]
    NC["node-c (perfil scale)"] --- VC[("volume node-c-data")]
  end
  I --> K
  GW --> CO & CE & NA & NB & NC
  CO & CE & NA & NB & NC <--> K
```

- **Build reproduzível:** Maven e Angular compilam dentro do Docker (multi-stage). O host só precisa de Docker.
- Uma imagem por componente; identidade e parâmetros por variáveis de ambiente (`NODE_ID`, `KAFKA_BOOTSTRAP`, `TICK_MS`, `NODE_TIMEOUT_MS`, `NODE_REMOVE_MS`, `CENTRAL_*`).
- Kafka com dois listeners: `kafka:19092` dentro da rede Docker e `localhost:9092` a partir do host.
- Cada JVM limitada a `-Xmx256m`; o Kafka tem um heap de 512 MB. O sistema completo corre num portátil com 8 GB.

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

## 4. Sequências de comunicação

**Ciclo normal (5 s reais = 1 h simulada)**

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
  C->>C: ronda: disponibilidade + Allocator (P1→P2→P3, proporcional dentro do nível)
  C->>C: regista as propostas (antes de publicar)
  C->>K: ENERGY_ALLOCATION_PROPOSED (key = destinatário)
  K->>A: proposta: descarregar X kWh da bateria
  A->>K: ENERGY_ALLOCATION_CONFIRMED (valor aplicado)
  K->>R: proposta: fornecer Y kWh
  R->>K: ENERGY_ALLOCATION_CONFIRMED (fornecido ≤ limite)
  K->>C: confirmações → compara proposto vs aplicado
```

**Falha, recuperação e remoção de um nó**

```mermaid
sequenceDiagram
  participant B as node-b
  participant K as Kafka
  participant C as Coordinator
  B--xK: deixa de publicar (crash ou paragem)
  C->>C: sem snapshot há > 25 s → offline
  C->>K: ENERGY_NODE_UNAVAILABLE (energy.system)
  C->>C: rondas seguintes excluem o node-b; propostas pendentes → "NÃO confirmou"
  alt volta dentro de 2 min
    B->>K: snapshot completo (dispositivos lidos do H2; seq continua a crescer)
    K->>C: aceite → "RECUPERADO" → volta à alocação
  else indisponível há > 2 min (ou DELETE do operador)
    C->>C: "REMOVIDO da rede"
  end
```

## 5. Contratos Kafka

### Tópicos

| Tópico | Partições | Chave | Produtores | Consumidores |
|---|---|---|---|---|
| `energy.node.events` | 3 | `nodeId` (ou `central`) | Consumer Nodes, Central | Coordinator (group `coordinator`, 3 threads) |
| `energy.allocations` | 3 | participante destinatário | Coordinator (PROPOSED), nós e Central (CONFIRMED) | cada nó (`node-<id>`), Central (`central`), Coordinator (`coordinator-confirmations`) |
| `energy.system` | 3 | `nodeId` | Coordinator | auditoria (consola Kafka) |

Tópicos criados explicitamente pelo `kafka-init` (`auto.create.topics.enable=false`).
**Chave `nodeId`:** todos os eventos de um nó vão para a mesma partição → **ordem garantida por nó** (o Kafka só garante ordem dentro de uma partição).

### Envelope (comum a todos os eventos)

```json
{
  "eventId": "6f1c…-uuid",          // identificador único → deduplicação
  "eventType": "ENERGY_DEFICIT_DETECTED",
  "nodeId": "node-b",                // emissor
  "seq": 1797301234567,              // monotónico por emissor; começa no relógio do arranque
  "tick": 42,                        // intervalo simulado / ronda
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
| `ENERGY_STORAGE_UPDATED` | node.events | Nó → alteração de bateria · Central → a cada tick | `NodeBalance` / `CentralState` |
| `ENERGY_SURPLUS_DETECTED` | node.events | Nó → tick em que **passa** a ter excedente | `NodeBalance` |
| `ENERGY_DEFICIT_DETECTED` | node.events | Nó → tick em que **passa** a ter défice | `NodeBalance` |
| `ENERGY_OFFER_CREATED` | node.events | Nó → ticks seguintes com excedente (oferta) | `NodeBalance` |
| `ENERGY_REQUEST_CREATED` | node.events | Nó → ticks seguintes com défice (pedido) | `NodeBalance` |
| `ENERGY_ALLOCATION_PROPOSED` | allocations | Coordinator → cada ronda, um por participante | `NodeAllocation` |
| `ENERGY_ALLOCATION_CONFIRMED` | allocations | Nó ou Central → depois de aplicar | `{round, nodeId, batteryDischargedKwh, batteryChargedKwh}` / `{round, nodeId, requestedKwh, suppliedKwh}` |
| `ENERGY_NODE_UNAVAILABLE` | system | Coordinator → participante sem estado há > `NODE_TIMEOUT_MS` | `{ "nodeId": "…" }` |

**Event-carried state transfer:** os eventos de estado levam **sempre o balanço completo**: se um se perder, o seguinte repõe o estado; o snapshot periódico serve também de heartbeat.

### Regras de processamento

| Situação | Tratamento | Onde |
|---|---|---|
| Entrega | Producers com `acks=all` e `enable.idempotence=true`; offset confirmado **depois** de processar (`ack-mode=record`) → *at-least-once* | `application.properties` |
| **Duplicado** | `eventId` já visto (janela de 10 000) → ignorado e contado | `NetworkState.isDuplicate`, `AllocationListener`, Central |
| **Atrasado / fora de ordem** | `seq ≤ último aceite do nó` → descartado (`ConcurrentHashMap.compute`, atómico por nó) | `NetworkState.applyNode` |
| **Inválido** | JSON mal formado, campos em falta, sem `eventId`/`nodeId` → descartado e contado | listeners |
| Payloads diferentes no mesmo tópico | Lê primeiro o cabeçalho (`EventHeader`), depois o payload tipado | listeners |
| **Confirmação** | Proposta registada antes de publicar; confirmação compara proposto vs aplicado (divergência > 1 Wh registada); sem confirmação em 3 rondas → "NÃO confirmou"; confirmações repetidas ignoradas | `ConfirmationTracker` |
| Reinício do Coordinator | `auto-offset-reset=latest`; estado reconstruído em ~1 tick a partir dos snapshots | — |
| Kafka indisponível | `max.block.ms=2000`: os nós continuam autónomos; o snapshot seguinte repõe o estado | `SnapshotPublisher` |

## 6. Regras de negócio

- **Potência ≠ energia.** Energia (kWh) = potência (kW) × ciclo de trabalho × horas do tick. Um dispositivo ligado fora do perfil consome 0 kWh.
- **Relógio simulado comum.** Cada nó deriva a hora simulada do relógio do sistema (`tempo / TICK_MS`): todos concordam sem trocar mensagens.
- **Estado guardado vs derivado.** Guarda-se só `enabled` (interruptor) e `health` (avaria); o estado mostrado é calculado a cada tick:

| Estado | Consumo | Produção |
|---|---|---|
| ACTIVO | ligado e dentro do perfil | a produzir agora |
| LIGADO | ligado, fora do perfil | — |
| DESLIGADO / INACTIVO | interruptor desligado | desactivado pelo utilizador |
| DISPONÍVEL | — | pronto, sem produzir (painel à noite) |
| INDISPONÍVEL | avaria: nunca conta | avaria: nunca conta |

  Um défice **não muda o estado** de nenhum dispositivo: a energia não satisfeita é um resultado da alocação.
- **Balanço local:** produção cobre consumo → excedente carrega baterias locais (até à capacidade e ao limite de carga) → défice descarrega baterias locais (só acima da reserva mínima e do limite de descarga) → o défice restante fica nas **prioridades mais baixas**.
- **Limites das baterias garantidos no próprio nó:** cada bateria tem um orçamento de kW por tick (o que sobra depois da operação local); as alocações da rede só consomem esse orçamento, mesmo que cheguem propostas repetidas.
- **Alocação (`Allocator`, função pura):**
  1. Fontes, por ordem: excedentes dos nós → baterias dos nós acima da reserva → Central (`min(limite, produção + reserva acima do mínimo)`).
  2. Défices servidos por prioridade **em toda a rede**: P1, depois P2, depois P3.
  3. **Dentro da mesma prioridade**, se a energia não chega, cada nó recebe a **mesma percentagem** do seu défice; o que sobrar completa quem ficou aquém.
  4. O que sobra é **energia não satisfeita**, por nó e por prioridade.
  5. O excedente que ainda sobra carrega baterias de outros nós.

## 7. Decisões técnicas

| # | Decisão | Alternativa rejeitada e porquê |
|---|---|---|
| D1 | Relógio simulado: 1 tick = 1 h a cada 5 s (configurável) | Tempo real: um dia solar não se demonstra em minutos |
| D2 | Snapshot completo a cada tick e após cada alteração | Eventos delta: uma perda deixava o estado inconsistente |
| D3 | Envelope com `eventId` + `seq` + chave `nodeId` | Sem `seq` não há forma de detectar eventos atrasados |
| D4 | O snapshot serve de heartbeat (timeout de 3 ticks) | Tópico de heartbeat separado: mecanismo a mais sem ganho |
| D5 | Estado do dispositivo derivado de `enabled` + `health` + perfil | Guardar "activo" à mão contradiz a regra da potência nominal |
| D6 | Prioridade por dispositivo (1–3); corte por prioridade em toda a rede | Prioridade por nó: menos granular |
| D7 | A Central publica o estado como um participante e confirma o que fornece | Pedido/resposta síncrono: acoplamento e bloqueio |
| D8 | Ingestão concorrente (3 partições) e decisão num ciclo único sobre um snapshot | Alocar a cada evento: condições de corrida |
| D9 | PROPOSED → CONFIRMED sem bloquear (*fire-and-verify*): o Coordinator verifica as confirmações de forma assíncrona e a ronda seguinte usa o estado real | 2PC: complexo e bloqueante |
| D10 | Um monitor por nó (`synchronized`): tick, API e alocações serializados; orçamento de kW por tick | Sem sincronização: perdas de actualização e limites ultrapassados |
| D11 | Justiça dentro da mesma prioridade: divisão proporcional ao défice | Ordem fixa por nome: favorecia sempre o mesmo nó |
| D12 | Hora simulada derivada do relógio físico (comum a todos os nós) | Contador por nó: nós em horas diferentes |
| D13 | Base de dados por serviço **com estado próprio** (nós e Central); Coordinator sem base | BD no Coordinator: segunda cópia de um estado derivado, a reconciliar |

Outras escolhas: **sem Eureka nem Spring Cloud Gateway** (a comunicação entre serviços é por Kafka; a UI usa o Nginx); **H2 em vez de MongoDB** (uma base por serviço sem contentores extra, relevante com 8 GB de RAM); **`spring-kafka` directo** em vez de Spring Cloud Stream (controlo explícito de chaves, offsets e ack).

**Teorema CAP:** o sistema privilegia **AP**: a vista do Coordinator é eventualmente consistente e converge em ~1 tick.

## 8. Concorrência, sincronização e tolerância a falhas

- **Concorrência:** 3 threads de consumo no Coordinator (uma por partição) + 1 para confirmações; nos nós, API, tick e alocações em threads diferentes.
- **Sincronização:** `ConcurrentHashMap.compute` por nó; um monitor por nó (D10); ronda de alocação numa só thread (D8).
- **Falhas tratadas:**
  - nó em baixo → detectado em ~25 s, excluído da alocação, reintegrado quando volta; removido da vista após 2 min (ou por `DELETE`);
  - Central em baixo → detectada ("Central INDISPONÍVEL"), défices passam a não satisfeitos; ao voltar recupera o estado da sua BD;
  - Coordinator reiniciado → estado reconstruído em ~1 tick; nós continuam autónomos entretanto;
  - Kafka em baixo → nós autónomos; reentregas tratadas pela deduplicação;
  - mensagens duplicadas, atrasadas ou inválidas → descartadas e contadas;
  - alocação não aplicada → detectada pela verificação das confirmações.
- **Detector de falhas por heartbeat:** não distingue um nó lento de um nó morto (falsos positivos sob carga extrema); o timeout é o compromisso entre rapidez de detecção e falsos positivos.

## 9. Execução

**Requisitos:** apenas Docker com Compose v2.

```bash
git clone https://github.com/AntonioThone/energy-platform.git && cd energy-platform
export COMPOSE_PARALLEL_LIMIT=1
docker compose up -d --build          # primeira vez: 5-10 min
scripts/seed.sh http://localhost:8000/api/nodes/node-a residencia
scripts/seed.sh http://localhost:8000/api/nodes/node-b escola
xdg-open http://localhost:8000
```

**API (através do gateway, `http://localhost:8000/api`)**

| Serviço | Endpoints |
|---|---|
| Nó | `GET/POST /nodes/{id}/devices` · `GET/PUT/DELETE /nodes/{id}/devices/{devId}` · `POST /nodes/{id}/devices/{devId}/enable\|disable\|fault\|repair` · `GET /nodes/{id}/node` |
| Coordinator | `GET /coordinator/network` · `GET /coordinator/log` · `DELETE /coordinator/network/nodes/{id}` |
| Central | `GET /central/central` · `PUT /central/central/config` |

O manual detalhado de execução e testes está em [`docs/Manual de Instrucoes e Testes.pdf`](docs/).

## 10. Testes

| Tipo | Como correr | Resultado obtido |
|---|---|---|
| Unitários: balanço | `cd consumer-node && ./mvnw test` | perfil fora de horas = 0 kWh; reserva mínima respeitada; défice na prioridade mais baixa; avaria não conta |
| Unitários: alocação | `cd coordinator && ./mvnw test` | **exemplo da secção 9 do enunciado** (+9/−6 → tudo satisfeito); P1 servido primeiro; empate dividido 50/50; limite da Central |
| Unitários: confirmações | `ConfirmationTrackerTest` | divergência detectada; confirmação repetida ignorada; falta de confirmação registada |
| Duplicados, atrasados, inválidos | `scripts/test-duplicate.sh` | +1 duplicado, +1 fora de ordem, +1 inválida; estado inalterado. Reentrega real do Kafka também observada e descartada |
| Concorrência | `scripts/test-concurrency.sh 40` | 40 pedidos paralelos → 40 × 201, nenhuma alteração perdida |
| Falha e recuperação | `scripts/test-failure.sh node-b` | indisponível em ~25 s; recuperado com os dispositivos persistidos |
| Persistência da Central | `docker compose restart central` | estado e configuração (ex.: 23 kWh, limite 2,5 kW) recuperados da BD |
| Remoção de nós | `scripts/remove-node.sh node-c` | `DELETE` 204; nó removido da vista; ao voltar, registado de novo |
| Escala | `scripts/scale.sh` | node-c entra sem alterar código |
| **Carga** | `scripts/test-load.sh 200 50` | 10 000 eventos de 200 nós sintéticos, todos processados em 8,8 s: **~1 140 eventos/s** (≈ 5 700 nós a 1 evento/5 s), CPU 73 %, memória estável (~275 MB) |

## 11. Guião das demonstrações obrigatórias

| # | Demonstração | Como |
|---|---|---|
| 1 | Rede com 2 nós, Coordinator e Central | `docker compose up -d` → separador **Rede** |
| 2 | Adicionar consumo | **Dispositivos** → node-b → *Adicionar*: ar condicionado 1,5 kW, 8h–20h, P2 → consumo e défice sobem |
| 3 | Adicionar produção | node-b → gerador 2 kW, constante → défice desce ou surge excedente |
| 4 | Adicionar bateria | node-b → bateria 10 kWh, armazenada 5, reserva 2, 3/3 kW → aparece em *Armazenamento* |
| 5 | Remover ou desactivar | *Desligar* / *Avaria* / *Remover* → balanço reavaliado no tick seguinte |
| 6 | Excedentes e défices | **Rede** de dia: node-a saldo +, node-b saldo − |
| 7 | Distribuir energia | Tabela **Alocação**: node-a → node-b por prioridade |
| 8 | Energia da Central | De noite (18h–6h) ou desactivando o painel do node-a → fonte "Central" |
| 9 | Insuficiência e prioridades | *Alterar configuração* da Central → limite 1 kW → energia não satisfeita > 0, primeiro em P3; dentro do mesmo nível, dividida proporcionalmente. Repor 3 kW |
| 10 | Interromper um nó | `scripts/test-failure.sh node-b` → "Indisponível" → "RECUPERADO" |

## 12. Onde alterar (modificações na avaliação)

| Pedido | Ficheiro |
|---|---|
| Novo atributo de dispositivo | `Device`, `DeviceRequest`, `DeviceService.apply`, formulário em `devices-page.ts` |
| Regra de alocação (ex.: Central antes das baterias) | ordem das fontes em `Allocator.allocate` |
| Justiça dentro da prioridade (proporcional ↔ por ordem) | 1.ª passagem em `Allocator.allocate` + `AllocatorTest` |
| Critério de prioridade | ciclo `for (p = 1..3)` em `Allocator` e `BalanceCalculator` |
| Tratamento de duplicados | `NetworkState.isDuplicate` · `AllocationListener` |
| Tempos (tick, detecção, remoção) | `TICK_MS` · `NODE_TIMEOUT_MS` · `NODE_REMOVE_MS` |
| Verificação de confirmações | `ConfirmationTracker` (janela, tolerância) |
| Parâmetros da Central | `CENTRAL_*` (estado inicial) ou `PUT /central/config` |

## 13. Limitações conhecidas

- Coordinator com uma só instância (sem eleição de líder): tolera reinícios mas não tem redundância activa.
- Detector de falhas por timeout: possíveis falsos positivos sob carga extrema do host.
- Hora simulada depende da sincronização dos relógios físicos (NTP).
- Sem dead-letter topic: mensagens inválidas são descartadas e contadas.
- Kafka com um broker (factor de replicação 1), adequado à demonstração.
- Sem autenticação.
- Transferências **lógicas**, como o enunciado admite.

## 14. Utilização de Inteligência Artificial

**Ferramenta:** Claude (Anthropic), usado em conversa durante o desenvolvimento.

**Partes produzidas com auxílio da IA:** análise do enunciado e plano por fases; proposta de arquitectura e decisões D1–D13; código dos três serviços Spring Boot, da interface Angular, Dockerfiles, Docker Compose, Nginx e scripts de teste; este README e o manual de testes.

**Trabalho do estudante:** configuração do ambiente (Ubuntu, Docker, Java 21, Node.js); execução e validação de cada fase; diagnóstico a partir dos logs (ex.: erro do Jackson 3 `FAIL_ON_NULL_FOR_PRIMITIVES`; base H2 local corrompida; nós com horas simuladas diferentes, que levou à D12); testes e revisão do código e das decisões.

O estudante assume a responsabilidade pela solução e por explicar e modificar qualquer parte dela.
