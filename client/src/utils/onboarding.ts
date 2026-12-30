import { migrateStorageKey } from './brand';

export function getTourStorageKey(role: 'TENANT' | 'LANDLORD', userId: number) {
  const key = `trozi_onboarding_v2_${role}_${userId}`;
  migrateStorageKey(key);
  return key;
}
