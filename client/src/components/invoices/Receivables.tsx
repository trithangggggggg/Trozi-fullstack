import { useState } from 'react';
import { usePortalQuery } from '../../hooks/usePortalQuery';
import { money, dateVN } from './billing';

type Bill = {
  id: number; contractId: number; roomName: string; roomNumber: string | null; tenantName: string;
  month: number; year: number; dueDate: string; totalAmount: number;
  status: 'UNPAID' | 'OVERDUE' | 'PENDING_CONFIRM';
};
type Ledger = { today: string; items: Bill[] };
const sum = (bills: Bill[]) => bills.reduce((s, i) => s + i.totalAmount, 0);
const pending = (i: Bill) => i.status === 'PENDING_CONFIRM';
const unpaid = (i: Bill) => !pending(i);

export function Receivables({ detail, confirm }: { detail: (id: number) => void; confirm: (id: number) => void }) {
  const { data, isPending, isError, refetch } = usePortalQuery<Ledger>('invoices', '/v1/invoices/landlord/receivables');
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState('all');
  if (isPending) return <p>Đang tải công nợ…</p>;
  if (isError || !data) return <button className="btn btn-outline" onClick={() => refetch()}>Tải lại công nợ</button>;
  const matches = data.items.filter(i => [i.contractId, i.roomName, i.roomNumber, i.tenantName].join(' ')
    .toLowerCase().includes(search.trim().toLowerCase()));
  const overdue = (i: Bill) => unpaid(i) && (i.status === 'OVERDUE' || i.dueDate < data.today);
  const groups = new Map<number, Bill[]>();
  for (const i of matches) {
    if (filter === 'overdue' && !overdue(i) || filter === 'pending' && !pending(i) ||
        filter === 'current' && (overdue(i) || pending(i))) continue;
    const group = groups.get(i.contractId) ?? [];
    group.push(i);
    groups.set(i.contractId, group);
  }

  return <section className="billing-panel">
    <div className="billing-tools">
      <input type="search" className="input-control" placeholder="Tìm phòng, khách hoặc mã hợp đồng"
        value={search} onChange={e => setSearch(e.target.value)}/>
      <select className="input-control" aria-label="Lọc công nợ" value={filter} onChange={e => setFilter(e.target.value)}>
        <option value="all">Tất cả khoản mở</option><option value="current">Chưa quá hạn</option>
        <option value="overdue">Quá hạn</option><option value="pending">Chờ xác nhận</option>
      </select>
    </div>
    <p>Tính đến {dateVN(data.today)} · Chỉ gồm hóa đơn chủ trọ thu trực tiếp. Khoản đã báo chuyển được tách riêng để tránh thu trùng.</p>
    <div className="billing-totals">
      <div>Còn phải thu<strong>{money(sum(matches.filter(unpaid)))}</strong></div>
      <div>Trong đó quá hạn<strong className="billing-error">{money(sum(matches.filter(overdue)))}</strong></div>
      <div>Chờ xác nhận<strong>{money(sum(matches.filter(pending)))}</strong></div>
    </div>
    {filter !== 'all' && <small>Tổng phía trên gồm mọi trạng thái khớp từ khóa. Danh sách dưới đã lọc theo trạng thái.</small>}
    {!groups.size && <p>{data.items.length ? 'Không có khoản nào khớp bộ lọc.' : 'Không còn hóa đơn cần thu hoặc đối soát.'}</p>}
    {[...groups].map(([id, bills]) => {
      const first = bills[0];
      return <article className="billing-card" key={id}>
        <div className="billing-heading">
          <strong>{first.roomName} {first.roomNumber} · {first.tenantName} · #{id}</strong>
          <b>Cần thu {money(sum(bills.filter(unpaid)))}</b>
        </div>
        {bills.map(i => {
          const days = Math.max(0, Math.round((Date.parse(data.today) - Date.parse(i.dueDate)) / 86400000));
          return <div className="billing-line" key={i.id}>
            <div>Tháng {i.month}/{i.year} · #{i.id}<small>Hạn {dateVN(i.dueDate)}</small></div>
            <span className={overdue(i) ? 'billing-error' : ''}>
              {pending(i) ? 'Chờ xác nhận' : overdue(i) ? 'Quá hạn ' + days + ' ngày' : 'Chưa quá hạn'}</span>
            <strong>{money(i.totalAmount)}</strong>
            <div>
              <button className="btn btn-outline btn-sm" onClick={() => detail(i.id)}>Chi tiết</button>
              {pending(i) && <button className="btn btn-primary btn-sm" onClick={() => confirm(i.id)}>Xác nhận tiền</button>}
            </div>
          </div>;
        })}
      </article>;
    })}
  </section>;
}
