import { Component, OnDestroy, effect, input, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { DeviceAction, api } from './api';
import { Device, DeviceRequest, DeviceType, DeviceView, NodeInfo, NodeView, ProductionProfile } from './models';
import { STATUS_LABEL, TYPE_LABEL, fmt } from './format';

interface DeviceForm {
  name: string; type: DeviceType; enabled: boolean; priority: number;
  powerKw: number | null; startHour: number | null; endHour: number | null; dutyCycle: number | null;
  productionProfile: ProductionProfile;
  capacityKwh: number | null; storedKwh: number | null; minReserveKwh: number | null;
  maxChargeKw: number | null; maxDischargeKw: number | null;
}

const emptyForm = (): DeviceForm => ({
  name: '', type: 'CONSUMPTION', enabled: true, priority: 2,
  powerKw: null, startHour: null, endHour: null, dutyCycle: 1, productionProfile: 'SOLAR',
  capacityKwh: null, storedKwh: null, minReserveKwh: null, maxChargeKw: null, maxDischargeKw: null,
});

const fromDevice = (d: Device): DeviceForm => ({
  name: d.name, type: d.type, enabled: d.enabled, priority: d.priority,
  powerKw: d.powerKw, startHour: d.startHour, endHour: d.endHour, dutyCycle: d.dutyCycle,
  productionProfile: d.productionProfile ?? 'CONSTANT',
  capacityKwh: d.capacityKwh, storedKwh: d.storedKwh, minReserveKwh: d.minReserveKwh,
  maxChargeKw: d.maxChargeKw, maxDischargeKw: d.maxDischargeKw,
});

function toRequest(f: DeviceForm): DeviceRequest {
  const base = { name: f.name.trim(), type: f.type, enabled: f.enabled };
  switch (f.type) {
    case 'CONSUMPTION':
      return { ...base, priority: f.priority, powerKw: f.powerKw ?? 0,
        startHour: f.startHour, endHour: f.endHour, dutyCycle: f.dutyCycle ?? 1 };
    case 'PRODUCTION':
      return { ...base, powerKw: f.powerKw ?? 0, productionProfile: f.productionProfile,
        startHour: f.productionProfile === 'WINDOW' ? f.startHour : null,
        endHour: f.productionProfile === 'WINDOW' ? f.endHour : null };
    case 'STORAGE':
      return { ...base, capacityKwh: f.capacityKwh ?? 0, storedKwh: f.storedKwh ?? 0,
        minReserveKwh: f.minReserveKwh ?? 0, maxChargeKw: f.maxChargeKw ?? 0, maxDischargeKw: f.maxDischargeKw ?? 0 };
  }
}

const TYPE_ORDER: Record<DeviceType, number> = { PRODUCTION: 0, STORAGE: 1, CONSUMPTION: 2 };

@Component({
  selector: 'app-devices-page',
  imports: [FormsModule],
  template: `
    <section class="toolbar">
      <div class="seg">
        @for (n of nodes(); track n.nodeId) {
          <button type="button" [class.on]="n.nodeId === selected()" (click)="select(n.nodeId)">
            <span class="dot" [class.ok]="n.online"></span>{{ n.nodeId }}
          </button>
        } @empty { <span class="muted pad">Nenhum nó registado no Coordinator.</span> }
      </div>
      <button class="btn primary" type="button" (click)="newDevice()" [disabled]="!selected()">Adicionar dispositivo</button>
    </section>

    @if (error()) { <p class="alert">{{ error() }}</p> }

    @if (info(); as i) {
      <section class="summary">
        <div><span class="lbl">Hora simulada</span><b>{{ (i.hourOfDay < 10 ? '0' : '') + i.hourOfDay }}:00</b></div>
        <div><span class="lbl">Produção</span><b>{{ fmt(i.balance?.productionKwh) }} kWh</b></div>
        <div><span class="lbl">Consumo</span><b>{{ fmt(i.balance?.consumptionKwh) }} kWh</b></div>
        <div><span class="lbl">Excedente</span><b class="pos">{{ fmt(i.balance?.surplusKwh) }} kWh</b></div>
        <div><span class="lbl">Défice</span><b class="neg">{{ fmt(i.balance?.deficitKwh) }} kWh</b></div>
        <div><span class="lbl">Baterias</span><b>{{ fmt(i.balance?.storedKwh) }} / {{ fmt(i.balance?.storageCapacityKwh) }} kWh</b></div>
        <div><span class="lbl">Recebido da rede</span><b>{{ fmt(i.lastAllocation?.receivedKwh) }} kWh</b></div>
      </section>
    }

    @if (showForm()) {
      <section class="panel mb">
        <header class="panel-h"><h2>{{ editingId() ? 'Editar dispositivo' : 'Novo dispositivo' }}</h2>
          <span class="muted">{{ selected() }}</span></header>
        <form class="form" (ngSubmit)="save()">
          <label>Nome<input name="name" [(ngModel)]="form.name" required></label>
          <label>Tipo
            <select name="type" [(ngModel)]="form.type" [disabled]="!!editingId()">
              <option value="CONSUMPTION">Consumo</option>
              <option value="PRODUCTION">Produção</option>
              <option value="STORAGE">Armazenamento</option>
            </select>
          </label>

          @if (form.type === 'CONSUMPTION') {
            <label>Potência nominal (kW)<input type="number" step="0.01" min="0" name="powerKw" [(ngModel)]="form.powerKw" required></label>
            <label>Prioridade
              <select name="priority" [(ngModel)]="form.priority">
                <option [ngValue]="1">1 — alta</option>
                <option [ngValue]="2">2 — média</option>
                <option [ngValue]="3">3 — baixa</option>
              </select>
            </label>
            <label>Início do perfil (h)<input type="number" min="0" max="23" name="startHour" [(ngModel)]="form.startHour" placeholder="contínuo"></label>
            <label>Fim do perfil (h)<input type="number" min="0" max="24" name="endHour" [(ngModel)]="form.endHour" placeholder="contínuo"></label>
            <label>Ciclo de trabalho (0–1)<input type="number" step="0.05" min="0" max="1" name="dutyCycle" [(ngModel)]="form.dutyCycle"></label>
          }

          @if (form.type === 'PRODUCTION') {
            <label>Capacidade de produção (kW)<input type="number" step="0.1" min="0" name="powerKw" [(ngModel)]="form.powerKw" required></label>
            <label>Perfil
              <select name="productionProfile" [(ngModel)]="form.productionProfile">
                <option value="SOLAR">Solar (6h–18h)</option>
                <option value="CONSTANT">Constante</option>
                <option value="WINDOW">Janela horária</option>
              </select>
            </label>
            @if (form.productionProfile === 'WINDOW') {
              <label>Início (h)<input type="number" min="0" max="23" name="startHour" [(ngModel)]="form.startHour"></label>
              <label>Fim (h)<input type="number" min="0" max="24" name="endHour" [(ngModel)]="form.endHour"></label>
            }
          }

          @if (form.type === 'STORAGE') {
            <label>Capacidade máxima (kWh)<input type="number" step="0.1" min="0" name="capacityKwh" [(ngModel)]="form.capacityKwh" required></label>
            <label>Energia armazenada (kWh)<input type="number" step="0.1" min="0" name="storedKwh" [(ngModel)]="form.storedKwh"></label>
            <label>Reserva mínima (kWh)<input type="number" step="0.1" min="0" name="minReserveKwh" [(ngModel)]="form.minReserveKwh"></label>
            <label>Limite de carga (kW)<input type="number" step="0.1" min="0" name="maxChargeKw" [(ngModel)]="form.maxChargeKw"></label>
            <label>Limite de descarga (kW)<input type="number" step="0.1" min="0" name="maxDischargeKw" [(ngModel)]="form.maxDischargeKw"></label>
          }

          <div class="form-actions">
            <button class="btn" type="button" (click)="cancel()">Cancelar</button>
            <button class="btn primary" type="submit" [disabled]="saving()">Guardar</button>
          </div>
        </form>
      </section>
    }

    <section class="panel">
      <table class="tbl">
        <thead><tr>
          <th>Dispositivo</th><th>Tipo</th><th>Estado</th><th>Prioridade</th>
          <th class="num">Potência / capacidade</th><th>Perfil / limites</th><th class="num">Agora</th><th></th>
        </tr></thead>
        <tbody>
          @for (d of devices(); track d.device.id) {
            <tr>
              <td>{{ d.device.name }}</td>
              <td>{{ typeLabel[d.device.type] }}</td>
              <td><span class="st" [attr.data-s]="d.status">{{ statusLabel[d.status] ?? d.status }}</span></td>
              <td>{{ d.device.type === 'CONSUMPTION' ? 'P' + d.device.priority : '—' }}</td>
              <td class="num">{{ spec(d.device) }}</td>
              <td class="small">{{ profile(d.device) }}</td>
              <td class="num">{{ fmt(d.energyKwh) }} kWh</td>
              <td class="actions">
                <button class="link" type="button" (click)="act(d, d.device.enabled ? 'disable' : 'enable')">
                  {{ d.device.enabled ? (d.device.type === 'CONSUMPTION' ? 'Desligar' : 'Desactivar') : (d.device.type === 'CONSUMPTION' ? 'Ligar' : 'Activar') }}
                </button>
                <button class="link" type="button" (click)="act(d, d.device.health === 'FAULT' ? 'repair' : 'fault')">
                  {{ d.device.health === 'FAULT' ? 'Reparar' : 'Avaria' }}
                </button>
                <button class="link" type="button" (click)="edit(d)">Editar</button>
                <button class="link danger" type="button" (click)="remove(d)">Remover</button>
              </td>
            </tr>
          } @empty {
            <tr><td colspan="8" class="empty muted">Sem dispositivos neste nó.</td></tr>
          }
        </tbody>
      </table>
    </section>
  `,
})
export class DevicesPage implements OnDestroy {
  readonly nodes = input<NodeView[]>([]);
  readonly selected = signal<string | null>(null);
  readonly devices = signal<DeviceView[]>([]);
  readonly info = signal<NodeInfo | null>(null);
  readonly error = signal<string | null>(null);
  readonly showForm = signal(false);
  readonly editingId = signal<string | null>(null);
  readonly saving = signal(false);
  readonly fmt = fmt;
  readonly typeLabel = TYPE_LABEL;
  readonly statusLabel = STATUS_LABEL;
  form: DeviceForm = emptyForm();
  private readonly timer = setInterval(() => this.load(), 2000);

  constructor() {
    effect(() => {
      const ns = this.nodes();
      if (this.selected() === null && ns.length > 0) {
        untracked(() => { this.selected.set(ns[0].nodeId); void this.load(); });
      }
    });
  }

  ngOnDestroy(): void { clearInterval(this.timer); }

  select(id: string): void {
    this.selected.set(id);
    this.devices.set([]);
    this.info.set(null);
    this.cancel();
    void this.load();
  }

  async load(): Promise<void> {
    const id = this.selected();
    if (!id) return;
    try {
      const [devs, info] = await Promise.all([api.devices(id), api.node(id)]);
      if (this.selected() !== id) return;
      devs.sort((a, b) => TYPE_ORDER[a.device.type] - TYPE_ORDER[b.device.type] || a.device.name.localeCompare(b.device.name));
      this.devices.set(devs);
      this.info.set(info);
      this.error.set(null);
    } catch (e) {
      this.error.set(`Nó ${id} inacessível (${(e as Error).message}). O Coordinator exclui-o da alocação até voltar.`);
    }
  }

  newDevice(): void { this.form = emptyForm(); this.editingId.set(null); this.showForm.set(true); }
  edit(d: DeviceView): void { this.form = fromDevice(d.device); this.editingId.set(d.device.id); this.showForm.set(true); }
  cancel(): void { this.showForm.set(false); this.editingId.set(null); }

  async save(): Promise<void> {
    const id = this.selected();
    if (!id || !this.form.name.trim()) { this.error.set('Indique o nome do dispositivo.'); return; }
    this.saving.set(true);
    try {
      const body = toRequest(this.form);
      const devId = this.editingId();
      if (devId) await api.updateDevice(id, devId, body);
      else await api.createDevice(id, body);
      this.cancel();
      await this.load();
    } catch (e) {
      this.error.set('Não foi possível guardar: ' + (e as Error).message);
    } finally {
      this.saving.set(false);
    }
  }

  async act(d: DeviceView, a: DeviceAction): Promise<void> {
    const id = this.selected();
    if (!id) return;
    try { await api.action(id, d.device.id, a); await this.load(); }
    catch (e) { this.error.set((e as Error).message); }
  }

  async remove(d: DeviceView): Promise<void> {
    const id = this.selected();
    if (!id || !confirm(`Remover "${d.device.name}" de ${id}?`)) return;
    try { await api.deleteDevice(id, d.device.id); await this.load(); }
    catch (e) { this.error.set((e as Error).message); }
  }

  spec(d: Device): string {
    return d.type === 'STORAGE' ? `${fmt(d.capacityKwh)} kWh` : `${fmt(d.powerKw)} kW`;
  }

  profile(d: Device): string {
    const win = d.startHour !== null && d.endHour !== null && d.startHour !== d.endHour
      ? `${d.startHour}h–${d.endHour}h` : null;
    switch (d.type) {
      case 'CONSUMPTION':
        return (win ?? 'Contínuo') + (d.dutyCycle < 1 ? ` · ${Math.round(d.dutyCycle * 100)}% do tempo` : '');
      case 'PRODUCTION':
        return d.productionProfile === 'SOLAR' ? 'Solar, 6h–18h'
             : d.productionProfile === 'WINDOW' ? (win ?? 'Janela') : 'Constante';
      case 'STORAGE':
        return `${fmt(d.storedKwh)} kWh armazenados · reserva ${fmt(d.minReserveKwh)} · carga ${fmt(d.maxChargeKw)} / descarga ${fmt(d.maxDischargeKw)} kW`;
    }
  }
}
