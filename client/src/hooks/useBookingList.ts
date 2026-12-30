import { useInfiniteQuery } from '@tanstack/react-query';
import api from '../apis/axiosClient';
import { useAuth } from '../store/AuthContext';
import type { PortalPage } from './usePortalQuery';

// Search only the masked fields the viewer can actually see. Load older history on demand.
export function useBookingList<T extends { id: number }>(path: string) {
  const { user } = useAuth();
  return useInfiniteQuery({
    queryKey: ['portal','requests',user?.id,'history-list',path],
    initialPageParam: 0,
    enabled: !!user,
    staleTime: 0,
    refetchOnWindowFocus: true,
    queryFn: async ({ pageParam, signal }) => (await api.get<PortalPage<T>>(path, {
      params: { page: pageParam, size: 100 }, signal,
    })).data,
    getNextPageParam: (page, _, index) =>
      page.content?.length && index + 1 < page.totalPages ? index + 1 : undefined,
    select: ({ pages }) => ({
      content: [...new Map(pages.flatMap(p => p.content ?? []).map(row => [row.id, row])).values()],
      totalElements: pages[0].totalElements,
    }),
  });
}
