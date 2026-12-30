import { useState } from 'react';

export function useTablePage<T>(rows: T[], size: number) {
  const [requested, setPage] = useState(1);
  const pages = Math.max(1, Math.ceil(rows.length / size));
  const page = Math.min(requested, pages);
  return { page, pages, setPage, rows: rows.slice((page - 1) * size, page * size) };
}
