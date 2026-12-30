import { useQuery } from '@tanstack/react-query';
import { useEffect } from 'react';
import api from '../apis/axiosClient';
import { useAuth } from '../store/AuthContext';

export type { PortalPage } from '../apis/portalRows';

export function usePortalQuery<T>(resource: string, path: string, load?: (path: string, signal: AbortSignal) => Promise<T>) {
  const { user, showToast } = useAuth();
  const query = useQuery({
    queryKey: ['portal', resource, user?.id, path],
    enabled: !!user,
    refetchOnMount: ['requests', 'invoices', 'contracts', 'reputation', 'blacklist'].includes(resource) ? 'always' : false,
    refetchOnWindowFocus: ['requests', 'invoices', 'contracts', 'reputation', 'blacklist'].includes(resource) ? 'always' : false,
    refetchInterval: resource === 'invoices' ? 60_000 : false,
    queryFn: ({ signal }) => load ? load(path, signal) : api.get<T>(path, { signal }).then(r => r.data),
  });
  useEffect(() => {
    if (query.isError) showToast('Không thể tải dữ liệu. Vui lòng thử lại.', 'error');
  }, [query.isError, showToast]);
  return query;
}
