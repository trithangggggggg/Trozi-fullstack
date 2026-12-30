export function TablePager({ page, pages, onChange }: {
  page: number; pages: number; onChange: (page: number) => void;
}) {
  return <nav className="compact-pager" aria-label="Phân trang bảng">
    <button type="button" disabled={page <= 1} onClick={() => onChange(page - 1)}>Trước</button>
    <span aria-live="polite">Trang {page} / {pages}</span>
    <button type="button" disabled={page >= pages} onClick={() => onChange(page + 1)}>Sau</button>
  </nav>;
}

export function TableSearch({ query, onQuery, placeholder, filter, onFilter, options, label }: {
  query: string; onQuery: (value: string) => void; placeholder: string;
  filter: string; onFilter: (value: string) => void; options: Record<string, string>; label: string;
}) {
  return <div className="compact-table-tools">
    <input type="search" className="input-control" aria-label={placeholder} placeholder={placeholder}
      value={query} onChange={e => onQuery(e.target.value)} />
    <select className="input-control" aria-label={label} value={filter} onChange={e => onFilter(e.target.value)}>
      <option value="">{label}</option>
      {Object.entries(options).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
    </select>
  </div>;
}
