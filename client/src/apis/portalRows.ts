import api from './axiosClient';

export interface PortalPage<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
}

// Screens with client-side search must filter all pages, including the final partial page.
export async function portalRows<T extends { id: number }>(path: string, signal?: AbortSignal): Promise<T[]> {
  const rows = new Map<number, T>();
  let pages = 1;
  for (let page = 0; page < pages; page++) {
    const { data } = await api.get<PortalPage<T> | T[]>(path, { params: { page, size: 200 }, signal });
    if (Array.isArray(data)) return data;
    if (page === 0) pages = data.totalPages ?? 1;
    if (!data.content.length) break;
    for (const item of data.content) rows.set(item.id, item);
  }
  return [...rows.values()];
}
