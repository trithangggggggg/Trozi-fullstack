import type { Activity } from '../components/OwnerActivity';
import { usePortalQuery } from './usePortalQuery';

interface Summary {
  activity?: Activity;
  score: number;
  history: { event:string; delta:number; scoreAfter:number; occurredAt:string }[];
}

export function useReputation(ownerId?: number) {
  return usePortalQuery<Summary>('reputation', ownerId ? '/admin/users/'+ownerId+'/reputation' : '/v1/landlord/reputation');
}
