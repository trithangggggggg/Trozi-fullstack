import { stripAccents } from './vietnamGeocoder';

export interface Costs {
  price: number;
  depositAmount?: number | null;
  electricityPrice?: number | null;
  waterPrice?: number | null;
  internetPrice?: number | null;
  cleaningFee?: number | null;
  parkingFee?: number | null;
  maxCapacity?: number | null;
}

export const USAGE_PRESETS = {
  low: { label: 'Ít', baseKwh: 60 },
  medium: { label: 'Vừa', baseKwh: 100 },
  high: { label: 'Nhiều', baseKwh: 160 },
};
export type UsageLevel = keyof typeof USAGE_PRESETS;
export type Preferences = { people: number; usage: UsageLevel; budget: number; place: string; strictBudget?: boolean };
export const defaults: Preferences = { people: 1, usage: 'medium', budget: 0, place: '' };
export const fmt = (value: number) => Math.round(value).toLocaleString('vi-VN') + ' đ';

export function readMatch(key: string): Preferences | null {
  try {
    const p = JSON.parse(sessionStorage.getItem(key) || 'null');
    if (p && Number.isSafeInteger(p.budget) && p.budget > 0 && [1, 2, 3, 4].includes(p.people)
        && Object.hasOwn(USAGE_PRESETS, p.usage) && typeof p.place === 'string') return p;
  } catch { /* Storage may be disabled. */ }
  return null;
}

export function estimate(room: Costs, people: number, usage: UsageLevel) {
  const estimatedKwh = USAGE_PRESETS[usage].baseKwh + (people - 1) * 35;
  const estimatedWaterM3 = people * 3;
  const elecCost = estimatedKwh * (room.electricityPrice ?? 3500);
  const waterCost = estimatedWaterM3 * (room.waterPrice ?? 25000);
  const fixedExtras = (room.internetPrice ?? 0) + (room.cleaningFee ?? 0) * people + (room.parkingFee ?? 0);
  const missing = [
    room.internetPrice == null && 'internet',
    room.cleaningFee == null && 'vệ sinh',
    room.parkingFee == null && 'gửi xe',
  ].filter(Boolean).join(', ');
  const provisional = Boolean(missing) || room.electricityPrice == null || room.waterPrice == null;
  const monthlyTotal = room.price + elecCost + waterCost + fixedExtras;
  const deposit = room.depositAmount ?? room.price;
  return {
    deposit,
    moveInTotal: room.price + deposit,
    estimatedKwh,
    estimatedWaterM3,
    elecCost,
    waterCost,
    fixedExtras,
    missing,
    provisional,
    monthlyTotal,
    perPerson: Math.ceil(monthlyTotal / people),
  };
}

type Candidate = Costs & {
  address: string; roomName: string; landlordVerified?: boolean; sampleListing?: boolean; status?: string;
};

/**
 * Portfolio edition room matcher: computes straightforward budget fit and keyword check.
 */
export function matchRoom(room: Candidate, p: Preferences) {
  const cost = estimate(room, p.people, p.usage);
  const balance = p.budget - cost.perPerson;
  const unavailable = room.sampleListing ? 'Phòng mẫu' :
    room.status && room.status !== 'DISPLAYING' ? 'Không còn trống' :
    room.maxCapacity != null && room.maxCapacity < p.people ? 'Không đủ chỗ' : '';
  const keyword = stripAccents(p.place).trim();
  const nearby = keyword && stripAccents(room.address + ' ' + room.roomName).includes(keyword);
  const budgetFit = p.budget > 0 && cost.perPerson > 0
    ? (balance >= 0 ? 100 : Math.max(0, Math.round((p.budget / cost.perPerson) * 100)))
    : null;
  const reason = [
    keyword && (nearby ? 'Khớp địa điểm' : 'Chưa khớp địa điểm'),
    !room.maxCapacity && 'Chưa rõ sức chứa',
    cost.provisional && 'Thiếu đơn giá',
    room.landlordVerified && 'Chủ đã xác thực',
  ].filter(Boolean).join(' · ');
  return { ...cost, balance, unavailable, score: unavailable || !p.budget ? null : budgetFit, reason };
}

export type Center = { lat: number; lng: number; name: string };

export function distanceFrom(center: Center, room: { latitude?: number; longitude?: number }) {
  if (room.latitude == null || room.longitude == null) return 'Chưa có vị trí';
  const rad = Math.PI / 180;
  const h = Math.sin((room.latitude - center.lat) * rad / 2) ** 2
    + Math.cos(center.lat * rad) * Math.cos(room.latitude * rad)
    * Math.sin((room.longitude - center.lng) * rad / 2) ** 2;
  const km = 12742 * Math.asin(Math.sqrt(Math.min(1, h)));
  return '≈ ' + (km < 1 ? Math.round(km * 1000) + ' m' : km.toLocaleString('vi-VN', { maximumFractionDigits: 2 }) + ' km');
}
