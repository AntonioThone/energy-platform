import { DeviceType, TransferKind } from './models';

const nf = new Intl.NumberFormat('pt-PT', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

export function fmt(v: number | null | undefined): string {
  return v === null || v === undefined ? '—' : nf.format(v);
}

export function pct(part: number, total: number): number {
  return total > 0 ? Math.max(0, Math.min(100, (part / total) * 100)) : 0;
}

export const STATUS_LABEL: Record<string, string> = {
  ACTIVO: 'Activo', LIGADO: 'Ligado · fora do perfil', DESLIGADO: 'Desligado',
  INACTIVO: 'Inactivo', DISPONIVEL: 'Disponível', INDISPONIVEL: 'Indisponível',
};

export const TYPE_LABEL: Record<DeviceType, string> = {
  CONSUMPTION: 'Consumo', PRODUCTION: 'Produção', STORAGE: 'Armazenamento',
};

export const KIND_LABEL: Record<TransferKind, string> = {
  SURPLUS: 'Excedente', BATTERY: 'Bateria', CENTRAL: 'Central', CHARGE: 'Carga de bateria',
};
