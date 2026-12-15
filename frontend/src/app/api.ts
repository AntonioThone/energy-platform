import { CentralState, DeviceRequest, DeviceView, NetworkView, NodeInfo } from './models';

/** Tudo passa pelo gateway Nginx: /api/coordinator, /api/central, /api/nodes/<id>. */
const BASE = '/api';

async function req<T>(method: string, url: string, body?: unknown): Promise<T> {
  const res = await fetch(BASE + url, {
    method,
    headers: body !== undefined ? { 'Content-Type': 'application/json' } : undefined,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) {
    let msg = `${res.status} ${res.statusText}`;
    try { const j = await res.json(); if (j?.message) msg = j.message; } catch { /* sem corpo */ }
    throw new Error(msg);
  }
  return (res.status === 204 ? undefined : await res.json()) as T;
}

export type DeviceAction = 'enable' | 'disable' | 'fault' | 'repair';

export const api = {
  network: () => req<NetworkView>('GET', '/coordinator/network'),
  log: () => req<string[]>('GET', '/coordinator/log'),
  configureCentral: (c: Record<string, number>) => req<CentralState>('PUT', '/central/central/config', c),
  node: (id: string) => req<NodeInfo>('GET', `/nodes/${id}/node`),
  devices: (id: string) => req<DeviceView[]>('GET', `/nodes/${id}/devices`),
  createDevice: (id: string, d: DeviceRequest) => req<DeviceView>('POST', `/nodes/${id}/devices`, d),
  updateDevice: (id: string, devId: string, d: DeviceRequest) => req<DeviceView>('PUT', `/nodes/${id}/devices/${devId}`, d),
  deleteDevice: (id: string, devId: string) => req<void>('DELETE', `/nodes/${id}/devices/${devId}`),
  action: (id: string, devId: string, a: DeviceAction) => req<DeviceView>('POST', `/nodes/${id}/devices/${devId}/${a}`),
};
