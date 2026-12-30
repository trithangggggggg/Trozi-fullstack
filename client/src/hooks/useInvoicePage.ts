import { useEffect, useState } from 'react';
import { usePortalQuery, type PortalPage } from './usePortalQuery';

export function useInvoicePage(role: 'tenant' | 'landlord') {
  const [currentPage, setCurrentPage] = useState(1);
  const [filters, setFilters] = useState({ month: '', year: '', status: '', search: '' });
  const changeFilter = (key: keyof typeof filters, value: string) => {
    setFilters(prev => ({ ...prev, [key]: value }));
    setCurrentPage(1);
  };
  const params = new URLSearchParams({ page: String(currentPage - 1), size: '10' });
  for (const [key, value] of Object.entries(filters)) {
    if (value.trim()) params.set(key, value.trim());
  }
  const query = usePortalQuery<PortalPage<any>>('invoices', '/v1/invoices/' + role + '?' + params);
  const totalPages = query.data?.totalPages;
  useEffect(() => {
    // The last invoice on this page may have just been removed or changed status.
    if (totalPages != null && currentPage > Math.max(1, totalPages)) {
      setCurrentPage(Math.max(1, totalPages));
    }
  }, [currentPage, totalPages]);
  return {
    filters, changeFilter, currentPage, setCurrentPage, totalPages: totalPages ?? 0,
    displayedInvoices: query.data?.content ?? [], loading: query.isPending,
    failed: query.isError && !query.data, refetch: query.refetch,
  };
}
