import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useAuth } from '../store/AuthContext';
import api from './axiosClient';
import { sessionGeneration } from './session';

export const coats = {
  mint: { name: 'Xanh ngọc', color: '#22bd88' },
  sky: { name: 'Xanh da trời', color: '#42a8f5' },
  lavender: { name: 'Tím oải hương', color: '#a184ee' },
};
export type Coat = keyof typeof coats;
export type Position = { x: number; y: number };
type Preferences = { color: Coat; position: Position | null };
type Change = Pick<Preferences, 'color'> | Pick<Preferences, 'position'>;
const path = '/me/mascot';

export function useMascotPreferences(preview = false) {
  const { user, showToast } = useAuth();
  const userId = preview ? undefined : user?.id;
  const client = useQueryClient();
  const key = ['mascot', userId];
  const session = sessionGeneration();
  const query = useQuery({
    queryKey: key,
    enabled: !!userId,
    queryFn: async ({ signal }) => (await api.get<Preferences>(path, { signal })).data,
    refetchOnMount: true,
    staleTime: 30_000,
  });
  const save = useMutation({
    scope: { id: 'mascot-' + userId },
    mutationFn: async (change: Change) => {
      if (!userId || session !== sessionGeneration()) throw new Error('Session changed');
      if ('color' in change) return api.put<Preferences>(path + '/color', change);
      return change.position ? api.put<Preferences>(path + '/position', change.position)
        : api.delete<Preferences>(path + '/position');
    },
    onSuccess: async ({ data }) => {
      await client.cancelQueries({ queryKey: key });
      if (session === sessionGeneration()) client.setQueryData(key, data);
    },
    onError: () => {
      if (session === sessionGeneration()) showToast('Chưa lưu được cài đặt linh vật. Vui lòng thử lại.', 'error');
    },
  });
  return { userId, query, save };
}
