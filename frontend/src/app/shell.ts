import { Component, OnDestroy, computed, signal } from '@angular/core';
import { api } from './api';
import { NetworkView } from './models';
import { NetworkPage } from './network-page';
import { DevicesPage } from './devices-page';

@Component({
  selector: 'app-root',
  imports: [NetworkPage, DevicesPage],
  template: `
    <header class="top">
      <div class="brand">
        <strong>Comunidade Energética</strong>
        <span>Gestão distribuída de produção, consumo e armazenamento</span>
      </div>
      <nav class="tabs">
        <button type="button" [class.on]="tab() === 'rede'" (click)="tab.set('rede')">Rede</button>
        <button type="button" [class.on]="tab() === 'dispositivos'" (click)="tab.set('dispositivos')">Dispositivos</button>
      </nav>
      <div class="meta">
        <span>Hora simulada <b>{{ hourLabel() }}</b></span>
        <span>Ronda <b>{{ net()?.lastAllocation?.round ?? '—' }}</b></span>
        <span class="conn" [class.bad]="error()">
          <span class="dot" [class.ok]="!error()"></span>{{ error() ? 'Coordinator sem ligação' : 'Coordinator ligado' }}
        </span>
      </div>
    </header>
    <main class="wrap">
      @if (tab() === 'rede') {
        <app-network-page [net]="net()" [log]="log()" />
      } @else {
        <app-devices-page [nodes]="net()?.nodes ?? []" />
      }
    </main>
  `,
})
export class Shell implements OnDestroy {
  readonly tab = signal<'rede' | 'dispositivos'>('rede');
  readonly net = signal<NetworkView | null>(null);
  readonly log = signal<string[]>([]);
  readonly error = signal(false);
  readonly hourLabel = computed(() => {
    const n = this.net()?.nodes.find(x => x.online && x.balance);
    return n?.balance ? String(n.balance.hourOfDay).padStart(2, '0') + ':00' : '—';
  });
  private readonly timer = setInterval(() => this.refresh(), 2000);

  constructor() { void this.refresh(); }

  async refresh(): Promise<void> {
    try {
      const [n, l] = await Promise.all([api.network(), api.log()]);
      this.net.set(n);
      this.log.set(l);
      this.error.set(false);
    } catch {
      this.error.set(true);
    }
  }

  ngOnDestroy(): void { clearInterval(this.timer); }
}
