import { Component, computed, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { api } from './api';
import { NetworkView } from './models';
import { KIND_LABEL, fmt, pct } from './format';

interface CentralForm {
  productionCapacityKw: number | null; supplyLimitKw: number | null;
  minReserveKwh: number | null; storageCapacityKwh: number | null;
}

@Component({
  selector: 'app-network-page',
  imports: [FormsModule],
  template: `
    @if (net(); as n) {
      <section class="kpis">
        <div><span class="lbl">Excedente na rede</span>
          <span class="val pos">{{ fmt(n.lastAllocation?.totalSurplusKwh) }} <small>kWh</small></span></div>
        <div><span class="lbl">Défice na rede</span>
          <span class="val neg">{{ fmt(n.lastAllocation?.totalDeficitKwh) }} <small>kWh</small></span></div>
        <div><span class="lbl">Fornecido pela central</span>
          <span class="val">{{ fmt(n.lastAllocation?.fromCentralKwh) }} <small>kWh</small></span></div>
        <div><span class="lbl">Energia não satisfeita</span>
          <span class="val" [class.danger]="(n.lastAllocation?.unmetKwh ?? 0) > 0">{{ fmt(n.lastAllocation?.unmetKwh) }} <small>kWh</small></span></div>
        <div><span class="lbl">Participantes disponíveis</span>
          <span class="val">{{ onlineCount() }}<small> / {{ n.nodes.length }}</small></span></div>
      </section>

      <div class="grid">
        <section class="panel">
          <header class="panel-h"><h2>Participantes</h2><span class="muted">valores por intervalo de 1 h simulada</span></header>
          <table class="tbl">
            <thead><tr>
              <th>Nó</th><th>Estado</th><th class="num">Produção</th><th class="num">Consumo</th>
              <th>Armazenamento</th><th class="num">Saldo</th><th class="num">Não satisfeito</th>
            </tr></thead>
            <tbody>
              @for (node of n.nodes; track node.nodeId) {
                <tr [class.off]="!node.online">
                  <td class="mono">{{ node.nodeId }}</td>
                  <td><span class="dot" [class.ok]="node.online"></span>{{ node.online ? 'Disponível' : 'Indisponível' }}</td>
                  <td class="num">{{ fmt(node.balance?.productionKwh) }}</td>
                  <td class="num">{{ fmt(node.balance?.consumptionKwh) }}</td>
                  <td>
                    @if (node.balance && node.balance.storageCapacityKwh > 0) {
                      <div class="bar"><span [style.width.%]="pct(node.balance.storedKwh, node.balance.storageCapacityKwh)"></span></div>
                      <span class="small">{{ fmt(node.balance.storedKwh) }} / {{ fmt(node.balance.storageCapacityKwh) }} kWh</span>
                    } @else { <span class="muted">—</span> }
                  </td>
                  <td class="num">
                    @if (node.balance; as b) {
                      @if (b.surplusKwh > 0) { <span class="pos">+{{ fmt(b.surplusKwh) }}</span> }
                      @else if (b.deficitKwh > 0) { <span class="neg">−{{ fmt(b.deficitKwh) }}</span> }
                      @else { {{ fmt(0) }} }
                    }
                  </td>
                  <td class="num" [class.danger]="unmet(n, node.nodeId) > 0">{{ fmt(unmet(n, node.nodeId)) }}</td>
                </tr>
              }
              @if (n.central; as c) {
                <tr class="central-row" [class.off]="!c.online">
                  <td class="mono">central</td>
                  <td><span class="dot" [class.ok]="c.online"></span>{{ c.online ? 'Reserva' : 'Indisponível' }}</td>
                  <td class="num">{{ fmt(c.state.productionKwh) }}</td>
                  <td class="num">—</td>
                  <td>
                    <div class="bar"><span [style.width.%]="pct(c.state.storedKwh, c.state.storageCapacityKwh)"></span></div>
                    <span class="small">{{ fmt(c.state.storedKwh) }} / {{ fmt(c.state.storageCapacityKwh) }} kWh</span>
                  </td>
                  <td class="num muted">até {{ fmt(c.state.supplyLimitKwh) }}</td>
                  <td class="num">—</td>
                </tr>
              }
            </tbody>
          </table>
          <p class="foot">Saldo positivo: excedente disponibilizado à rede. Saldo negativo: défice depois de usar as baterias locais acima da reserva mínima.</p>
        </section>

        <section class="panel">
          <header class="panel-h"><h2>Central de produção e reserva</h2></header>
          @if (n.central; as c) {
            @if (!c.online) { <p class="alert inset">Central indisponível: os défices que os nós não cubram ficam por satisfazer.</p> }
            <dl class="kv">
              <dt>Produção no intervalo</dt><dd>{{ fmt(c.state.productionKwh) }} kWh</dd>
              <dt>Energia armazenada</dt><dd>{{ fmt(c.state.storedKwh) }} kWh</dd>
              <dt>Capacidade da reserva</dt><dd>{{ fmt(c.state.storageCapacityKwh) }} kWh</dd>
              <dt>Reserva mínima</dt><dd>{{ fmt(c.state.minReserveKwh) }} kWh</dd>
              <dt>Limite de fornecimento</dt><dd>{{ fmt(c.state.supplyLimitKwh) }} kWh</dd>
            </dl>
          } @else { <p class="empty muted">Sem dados da central.</p> }
          <details class="cfg"><summary>Alterar configuração</summary>
          <form class="form compact" (ngSubmit)="applyCentral()">
            <label>Produção (kW)<input type="number" step="0.1" min="0" name="p" [(ngModel)]="cfg.productionCapacityKw"></label>
            <label>Limite de fornecimento (kW)<input type="number" step="0.1" min="0" name="l" [(ngModel)]="cfg.supplyLimitKw"></label>
            <label>Reserva mínima (kWh)<input type="number" step="0.1" min="0" name="r" [(ngModel)]="cfg.minReserveKwh"></label>
            <label>Capacidade (kWh)<input type="number" step="1" min="0" name="c" [(ngModel)]="cfg.storageCapacityKwh"></label>
            <div class="form-actions"><button class="btn" type="submit">Aplicar</button></div>
          </form></details>
          @if (cfgMsg()) { <p class="msg">{{ cfgMsg() }}</p> }
        </section>

        <section class="panel">
          <header class="panel-h"><h2>Alocação</h2>
            <span class="muted">ronda {{ n.lastAllocation?.round ?? '—' }}</span></header>
          @if (n.lastAllocation && n.lastAllocation.transfers.length > 0) {
            <table class="tbl">
              <thead><tr><th>Origem</th><th>Destino</th><th>Fonte</th><th>Prioridade</th><th class="num">Energia (kWh)</th></tr></thead>
              <tbody>
                @for (t of n.lastAllocation.transfers; track $index) {
                  <tr>
                    <td class="mono">{{ t.from }}</td>
                    <td class="mono">{{ t.to }}</td>
                    <td>{{ kindLabel[t.kind] }}</td>
                    <td>{{ t.priority > 0 ? 'P' + t.priority : '—' }}</td>
                    <td class="num">{{ fmt(t.kwh) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          } @else { <p class="empty muted">Sem transferências nesta ronda.</p> }
        </section>

        <section class="panel">
          <header class="panel-h"><h2>Registo de operações</h2></header>
          <ol class="log">
            @for (line of log().slice(0, 60); track $index) { <li [title]="line">{{ line }}</li> }
            @empty { <li class="muted">Sem operações registadas.</li> }
          </ol>
        </section>
      </div>

      <p class="stats">
        Eventos aceites {{ n.stats.accepted }} · Duplicados ignorados {{ n.stats.duplicates }} ·
        Fora de ordem descartados {{ n.stats.outOfOrder }} · Mensagens inválidas {{ n.stats.invalid }}<br>
        Confirmações recebidas {{ n.confirmations?.confirmed ?? 0 }} · Divergências {{ n.confirmations?.divergences ?? 0 }} ·
        Sem confirmação {{ n.confirmations?.missing ?? 0 }} · Última ronda fechada: {{ n.confirmations?.lastRound ?? '—' }}
      </p>
    } @else {
      <p class="muted">A ligar ao Coordinator…</p>
    }
  `,
})
export class NetworkPage {
  readonly net = input<NetworkView | null>(null);
  readonly log = input<string[]>([]);
  readonly fmt = fmt;
  readonly pct = pct;
  readonly kindLabel = KIND_LABEL;
  readonly cfgMsg = signal<string | null>(null);
  readonly onlineCount = computed(() => this.net()?.nodes.filter(n => n.online).length ?? 0);
  cfg: CentralForm = { productionCapacityKw: null, supplyLimitKw: null, minReserveKwh: null, storageCapacityKwh: null };

  unmet(n: NetworkView, id: string): number {
    const m = n.lastAllocation?.unmetByNode?.[id];
    return m ? Object.values(m).reduce((a, b) => a + b, 0) : 0;
  }

  async applyCentral(): Promise<void> {
    const body: Record<string, number> = {};
    for (const [k, v] of Object.entries(this.cfg)) if (v !== null && v !== undefined) body[k] = Number(v);
    if (Object.keys(body).length === 0) { this.cfgMsg.set('Indique pelo menos um valor.'); return; }
    try {
      await api.configureCentral(body);
      this.cfg = { productionCapacityKw: null, supplyLimitKw: null, minReserveKwh: null, storageCapacityKwh: null };
      this.cfgMsg.set('Configuração aplicada. A rede é reavaliada na ronda seguinte.');
    } catch (e) {
      this.cfgMsg.set('Não foi possível aplicar: ' + (e as Error).message);
    }
  }
}
