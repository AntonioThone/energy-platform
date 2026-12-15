export interface NodeBalance {
  hourOfDay: number; productionKwh: number; consumptionKwh: number;
  consumptionByPriority: Record<string, number>;
  batteryChargedKwh: number; batteryDischargedKwh: number;
  surplusKwh: number; deficitKwh: number; deficitByPriority: Record<string, number>;
  storedKwh: number; storageCapacityKwh: number; storageAvailableKwh: number; storageRoomKwh: number;
}
export interface NodeView {
  nodeId: string; balance: NodeBalance | null; lastSeq: number; lastTick: number;
  lastSeenMillis: number; online: boolean;
}
export interface CentralState {
  productionKwh: number; storedKwh: number; storageCapacityKwh: number;
  minReserveKwh: number; supplyLimitKwh: number;
}
export interface CentralView { state: CentralState; lastSeq: number; lastSeenMillis: number; online: boolean; }
export type TransferKind = 'SURPLUS' | 'BATTERY' | 'CENTRAL' | 'CHARGE';
export interface Transfer { from: string; to: string; kwh: number; kind: TransferKind; priority: number; }
export interface AllocationResult {
  round: number; transfers: Transfer[]; unmetByNode: Record<string, Record<string, number>>;
  totalSurplusKwh: number; totalDeficitKwh: number; fromCentralKwh: number; unmetKwh: number;
}
export interface Stats { accepted: number; duplicates: number; outOfOrder: number; invalid: number; }
export interface NetworkView {
  nodes: NodeView[]; central: CentralView | null; lastAllocation: AllocationResult | null; stats: Stats;
  confirmations?: { confirmed: number; divergences: number; missing: number; lastRound: string };
}

export type DeviceType = 'CONSUMPTION' | 'PRODUCTION' | 'STORAGE';
export type ProductionProfile = 'SOLAR' | 'CONSTANT' | 'WINDOW';
export interface Device {
  id: string; name: string; type: DeviceType; enabled: boolean; health: 'OK' | 'FAULT';
  priority: number; powerKw: number; startHour: number | null; endHour: number | null; dutyCycle: number;
  productionProfile: ProductionProfile | null;
  capacityKwh: number; storedKwh: number; minReserveKwh: number; maxChargeKw: number; maxDischargeKw: number;
}
export interface DeviceView { device: Device; status: string; energyKwh: number; }
export interface NodeAllocation {
  round: number; nodeId: string; receivedKwh: number; sentKwh: number;
  batteryDischargeKwh: number; batteryChargeKwh: number; unmetByPriority: Record<string, number>;
}
export interface NodeInfo {
  nodeId: string; tick: number; hourOfDay: number;
  balance: NodeBalance | null; lastAllocation: NodeAllocation | null;
}
export interface DeviceRequest {
  name: string; type: DeviceType; enabled?: boolean; priority?: number; powerKw?: number;
  startHour?: number | null; endHour?: number | null; dutyCycle?: number;
  productionProfile?: ProductionProfile | null;
  capacityKwh?: number; storedKwh?: number; minReserveKwh?: number; maxChargeKw?: number; maxDischargeKw?: number;
}
