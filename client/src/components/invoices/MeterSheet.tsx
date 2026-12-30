import { useRef, useState } from 'react';
import { CheckCheck, ClipboardCheck, Zap, Droplets } from 'lucide-react';
import axios from 'axios';
import api from '../../apis/axiosClient';
import { usePortalQuery } from '../../hooks/usePortalQuery';
import { useAuth } from '../../store/AuthContext';

import { money, dateVN, meterLabels, type Readings } from './billing';

type Row = {
  contract: { id: number; roomName: string; tenantName: string; internetPrice: number | null;
    cleaningFee: number | null; headcount: number; electricityPrice: number; waterPrice: number };
  invoiceId: number | null; current: Readings | null; previous: Readings | null; next: Readings | null;
  previousElectricity: number | null; previousWater: number | null;
  handover?: { date: string; electricity: number; water: number } | null;
  startsAtHandover?: boolean;
};
type Draft = Record<keyof Readings | 'serviceFee' | 'internetFee' | 'additionalFee', string>;
type Quote = {
  contractId: number; tenantName: string; roomName: string; start: string; end: string; dueDate: string;
  readings: Readings; electricity: number; water: number; rent: number; electricityFee: number;
  waterFee: number; internetFee: number; serviceFee: number; additionalFee: number; total: number;
};
const optional = (v: string) => v === '' ? null : Number(v);
const linkedStart = (row: Row) => !!row.previous || !!(row.startsAtHandover && row.handover);
const initial = (row: Row): Draft => ({
  electricityStart: String(row.previous?.electricityEnd ?? (row.startsAtHandover ? row.handover?.electricity : null) ?? ''),
  waterStart: String(row.previous?.waterEnd ?? (row.startsAtHandover ? row.handover?.water : null) ?? ''),
  electricityEnd: String(row.next?.electricityStart ?? ''), waterEnd: String(row.next?.waterStart ?? ''),
  internetFee: '', serviceFee: '', additionalFee: '',
});
function item(row: Row, draft: Draft, month: number, year: number) {
  return {
    month, year, contractId: row.contract.id,
    readings: {
      electricityStart: Number(draft.electricityStart), electricityEnd: Number(draft.electricityEnd),
      waterStart: Number(draft.waterStart), waterEnd: Number(draft.waterEnd),
    },
    internetFee: optional(draft.internetFee), serviceFee: optional(draft.serviceFee),
    additionalFee: optional(draft.additionalFee),
  };
}
function invalid(d: Draft) {
  return Object.keys(meterLabels).some(k => d[k as keyof Readings] === '') ||
    Number(d.electricityStart) > Number(d.electricityEnd) || Number(d.waterStart) > Number(d.waterEnd) ||
    Object.values(d).some(v => !Number.isFinite(Number(v)) || Number(v) < 0);
}
function MeterPair({ kind, draft, row, change }: {
  kind: 'electricity' | 'water'; draft: Draft; row: Row; change: (key: keyof Draft, value: string) => void;
}) {
  const power = kind === 'electricity';
  const start = power ? 'electricityStart' : 'waterStart';
  const end = power ? 'electricityEnd' : 'waterEnd';
  const last = power ? row.previousElectricity : row.previousWater;
  const unit = power ? ' kWh' : ' m³';
  const price = power ? row.contract.electricityPrice : row.contract.waterPrice;
  const diff = draft[start] !== '' && draft[end] !== '' ?
    Math.round((Number(draft[end]) - Number(draft[start])) * 1000) / 1000 : null;
  const high = diff != null && last != null && last > 0 && diff > last * 1.5;
  return <div className="meter-pair">
    <strong>{power ? <Zap size={15}/> : <Droplets size={15}/>} {power ? 'Điện' : 'Nước'} · {price == null ? unit : money(price) + '/' + unit.trim()}</strong>
    <div className="meter-inputs">
      {([start, end] as const).map(key => <label key={key}>{key === start ? 'Đầu kỳ' : 'Cuối kỳ'}
        <input className="input-control" aria-label={meterLabels[key]} type="number" min="0" max="999999999"
          step="0.001" inputMode="decimal" placeholder="—" value={draft[key]}
          readOnly={key === start ? linkedStart(row) : !!row.next}
          onChange={e => change(key, e.target.value)} />
      </label>)}
    </div>
    <small className={diff != null && diff < 0 ? 'billing-error' : high ? 'billing-warning' : ''}>
      {diff == null ? 'Chưa đủ số liệu' : diff < 0 ? 'Số cuối nhỏ hơn số đầu' : diff.toLocaleString('vi-VN') + unit}
      {last != null && ' · Kỳ trước ' + last.toLocaleString('vi-VN') + unit}
      {high && ' · Tăng hơn 50%, hãy kiểm tra'}
    </small>
  </div>;
}
const currentPeriod = () => new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Ho_Chi_Minh', year: 'numeric', month: '2-digit',
}).format(new Date());

export function MeterSheet({ detail }: { detail: (id: number) => void }) {
  const [period, setPeriod] = useState(currentPeriod);
  const [year, month] = period.split('-').map(Number);
  const [search, setSearch] = useState('');
  const [drafts, setDrafts] = useState<Record<number, Draft>>({});
  const [selected, setSelected] = useState<number[]>([]);
  const [preview, setPreview] = useState<{ items: ReturnType<typeof item>[]; reviewed: Quote[] }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [receipt, setReceipt] = useState<number[]>([]);
  const lock = useRef(false);
  const { showToast } = useAuth();
  const query = usePortalQuery<Row[]>('invoices', '/v1/invoices/landlord/meters?month=' + month + '&year=' + year);
  const rows = query.data ?? [];
  const visible = rows.filter(({contract: c}) =>
    [c.id, c.roomName, c.tenantName].join(' ').toLowerCase().includes(search.toLowerCase().trim()));
  const available = visible.filter(r => !r.invoiceId).map(r => r.contract.id);
  const chosen = rows.filter(r => !r.invoiceId && selected.includes(r.contract.id));
  const draftFor = (row: Row) => {
    const draft = drafts[row.contract.id];
    const defaults = initial(row);
    if (!draft) return defaults;
    return {
      ...draft,
      electricityStart: linkedStart(row) ? defaults.electricityStart : draft.electricityStart,
      waterStart: linkedStart(row) ? defaults.waterStart : draft.waterStart,
      electricityEnd: row.next ? defaults.electricityEnd : draft.electricityEnd,
      waterEnd: row.next ? defaults.waterEnd : draft.waterEnd,
    };
  };
  const unfinished = chosen.filter(row => invalid(draftFor(row)));
  const all = available.length > 0 && available.every(id => selected.includes(id));
  const select = (ids: number[], checked: boolean) => {
    setSelected(old => checked ? Array.from(new Set([...old, ...ids])) : old.filter(id => !ids.includes(id)));
    setError('');
  };

  async function submit() {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setError('');
    setReceipt([]);
    try {
      if (!preview) {
        const items = chosen.map(row => item(row, draftFor(row), month, year));
        const { data } = await api.post<Quote[]>('/v1/invoices/landlord/batch/preview', { items });
        setPreview({ items, reviewed: data });
      } else {
        const { data } = await api.post<number[]>('/v1/invoices/landlord/batch', preview);
        setReceipt(data);
        const issued = new Set(preview.items.map(i => i.contractId));
        setDrafts(old => Object.fromEntries(Object.entries(old).filter(([id]) => !issued.has(Number(id)))));
        setSelected([]);
        setPreview(undefined);
        setSearch('');
        showToast('Đã phát hành ' + data.length + ' hóa đơn và thông báo cho người thuê.', 'success');
        await query.refetch();
      }
    } catch (e) {
      setError((axios.isAxiosError(e) && e.response?.data?.message) ||
        'Chưa xác minh được kết quả. Hãy tải lại bảng và kiểm tra trước khi gửi lại.');
      if (axios.isAxiosError(e) && e.response?.status === 409) {
        setPreview(undefined);
        await query.refetch();
      }
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  return <section className="billing-panel">
    <div className="billing-tools">
      <label>Kỳ hóa đơn
        <input className="input-control" aria-label="Kỳ hóa đơn" type="month" value={period} min="2000-01" max="2100-12"
          disabled={busy || !!preview} onChange={e => {
            if (!e.target.validity.valid || !e.target.value) return;
            if (Object.keys(drafts).length && !window.confirm('Đổi kỳ sẽ bỏ các chỉ số chưa chốt. Tiếp tục?')) return;
            setPeriod(e.target.value); setDrafts({}); setSelected([]); setError(''); setReceipt([]);
          }} />
      </label>
      {!preview && <input className="input-control" type="search" placeholder="Tìm phòng, khách hoặc mã hợp đồng"
        value={search} onChange={e => setSearch(e.target.value)} />}
      {!preview && <button className="btn btn-outline" disabled={busy} onClick={() => {
        if (Object.keys(drafts).length && !window.confirm('Tải lại sẽ bỏ chỉ số chưa chốt. Tiếp tục?')) return;
        setDrafts({}); setSelected([]); setError(''); void query.refetch();
      }}>Tải lại bảng</button>}
    </div>
    {!!receipt.length && !preview && <div className="billing-receipt" role="status">Đã phát hành
      {receipt.map(id => <button key={id} className="btn btn-outline btn-sm" onClick={() => detail(id)}>#{id}</button>)}
    </div>}
    {preview ? <>
      <h3>Kiểm tra trước khi phát hành</h3>
      <p>Chốt sẽ tạo hóa đơn và gửi thông báo cho từng khách thuê. Tiền thuê tính theo tháng.</p>
      {preview.reviewed.map(q => <article className="billing-card" key={q.contractId}>
        <div className="billing-heading"><strong>#{q.contractId} · {q.roomName} · {q.tenantName}</strong>
          <b>{money(q.total)}</b></div>
        <small>{dateVN(q.start)} – {dateVN(q.end)} · Hạn nộp {dateVN(q.dueDate)}</small>
        <div className="billing-charges">
          <span>Tiền phòng <b>{money(q.rent)}</b></span>
          <span>Điện {q.readings.electricityStart} → {q.readings.electricityEnd} ({q.electricity} kWh) <b>{money(q.electricityFee)}</b></span>
          <span>Nước {q.readings.waterStart} → {q.readings.waterEnd} ({q.water} m³) <b>{money(q.waterFee)}</b></span>
          <span>Internet <b>{money(q.internetFee)}</b></span><span>Dịch vụ <b>{money(q.serviceFee)}</b></span>
          <span>Phát sinh <b>{money(q.additionalFee)}</b></span>
        </div>
      </article>)}
    </> : <>
      <p>Số đầu lấy từ kỳ liền trước hoặc biên bản nhận phòng cùng ngày. Nếu chưa có mốc liền kề, nhập số thực tế lúc bắt đầu kỳ.</p>
      {query.isPending ? <p>Đang tải chỉ số…</p> : query.isError ? <p role="alert">Không tải được bảng điện nước.</p> :
        !visible.length ? <p>Không có hợp đồng phù hợp trong kỳ này.</p> : <>
          <label className="meter-check"><input type="checkbox" checked={all} disabled={!available.length || busy}
            onChange={e => select(available, e.target.checked)} /> Chọn tất cả phòng chưa chốt đang hiển thị ({available.length})</label>
          {visible.map(row => {
            const c = row.contract;
            const d = draftFor(row);
            const change = (key: keyof Draft, value: string) => {
              setDrafts(old => ({ ...old, [c.id]: { ...d, [key]: value } }));
              select([c.id], true);
            };
            return <article key={c.id} className="billing-card" aria-label={c.roomName}>
              <div className="billing-heading">
                <label className="meter-check">{!row.invoiceId && <input type="checkbox" disabled={busy}
                  checked={selected.includes(c.id)} onChange={e => select([c.id], e.target.checked)} />}
                  <strong>{c.roomName}</strong> · {c.tenantName} · #{c.id}
                </label>
                {row.invoiceId ? <button className="btn btn-outline btn-sm" onClick={() => detail(row.invoiceId!)}>
                  Đã lập #{row.invoiceId}</button> : <small>{row.previous ? 'Đã nối chỉ số kỳ trước'
                    : row.startsAtHandover ? 'Đã lấy chỉ số nhận phòng' : 'Cần nhập số đầu kỳ'}
                  {row.next && ' · Số cuối theo kỳ sau'}</small>}
              </div>
              {row.invoiceId ? row.current && <small>Điện {row.current.electricityStart} → {row.current.electricityEnd} kWh
                · Nước {row.current.waterStart} → {row.current.waterEnd} m³</small> :
              <fieldset disabled={busy}>
                {row.handover && !row.previous && <small>Nhận phòng {dateVN(row.handover.date)} · Điện {row.handover.electricity} kWh · Nước {row.handover.water} m³</small>}
                <div className="meter-grid">
                  <MeterPair kind="electricity" draft={d} row={row} change={change}/>
                  <MeterPair kind="water" draft={d} row={row} change={change}/>
                </div>
                <details><summary>Phí Internet, dịch vụ và phát sinh</summary>
                  <div className="billing-charges">
                    {(['internetFee', 'serviceFee', 'additionalFee'] as const).map((key, i) =>
                      <label key={key}>{['Internet','Dịch vụ','Phát sinh'][i]} (đ)
                        <input type="number" min="0" className="input-control" value={d[key]}
                          placeholder={String([c.internetPrice ?? 0, (c.cleaningFee ?? 0) * c.headcount, 0][i])}
                          onChange={e => change(key, e.target.value)} /></label>)}
                  </div>
                  <small>Mặc định tính dịch vụ cho {c.headcount} người. Nhập 0 để miễn phí. Ghi phí gửi xe nếu có vào khoản phát sinh.</small>
                </details>
              </fieldset>}
            </article>;
          })}
        </>}
    </>}
    <div className="billing-actions">
      {error && <p role="alert" className="billing-error">{error}</p>}
      {preview ? <>
        <strong>Tổng {money(preview.reviewed.reduce((s,q) => s + q.total, 0))}</strong>
        <button className="btn btn-outline" disabled={busy} onClick={() => { setPreview(undefined); setError(''); }}>Sửa chỉ số</button>
        <button className="btn btn-primary" disabled={busy} onClick={submit}><CheckCheck size={17}/>
          {busy ? 'Đang chốt…' : 'Chốt ' + preview.reviewed.length + ' hóa đơn'}</button>
      </> : <>
        <span>Đã chọn {chosen.length}/50 {chosen.length > 50 ? '· Tối đa 50 mỗi lần' :
          unfinished.length ? '· Kiểm tra ' + unfinished.map(r => '#' + r.contract.id).join(', ') : ''}</span>
        <button className="btn btn-primary" disabled={busy || query.isError || !chosen.length || chosen.length > 50 || !!unfinished.length}
          onClick={submit}><ClipboardCheck size={17}/>{busy ? 'Đang tính…' : 'Xem trước hóa đơn'}</button>
      </>}
    </div>
  </section>;
}
