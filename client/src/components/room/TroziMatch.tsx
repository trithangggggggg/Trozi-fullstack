import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useQueries } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { Check, Columns2, SlidersHorizontal, X } from 'lucide-react';
import { roomDetailOptions } from '../../apis/roomDetail';
import { distanceFrom, type Center, defaults, fmt, matchRoom, USAGE_PRESETS, type Preferences, type UsageLevel } from '../../utils/troziMatch';
import { RoomImageSlider } from '../RoomImageSlider';
import './TroziMatch.css';

export function Sheet({ title, close, children }: { title: string; close: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current!;
    dialog.showModal();
    return () => dialog.close();
  }, []);
  return <dialog className="tm-dialog" ref={ref} aria-label={title} onCancel={close}>
    <header><h2>{title}</h2><button type="button" aria-label="Đóng" onClick={close}><X size={20}/></button></header>
    {children}
  </dialog>;
}

export function MatchSetup({ current, apply, close }: {
  current: Preferences | null; apply: (p: Preferences) => void; close: () => void;
}) {
  const [draft, set] = useState(current ?? defaults);
  return <Sheet title="Trozi Match" close={close}>
    <form className="tm-form" onSubmit={e => {
      e.preventDefault();
      if (draft.budget > 0) apply({ ...draft, place: draft.place.trim() });
    }}>
      <p>Chọn phòng theo chi phí mỗi người sau khi cộng điện, nước và dịch vụ.</p>
      <label>Ngân sách mỗi người / tháng (đ)
        <input required inputMode="numeric" placeholder="VD 3.000.000" value={draft.budget ? draft.budget.toLocaleString('vi-VN') : ''}
          onChange={e => set({ ...draft, budget: Number(e.target.value.replace(/\D/g, '').slice(0, 10)) })} />
      </label>
      <label className="discovery-check">
        <input type="checkbox" checked={!!draft.strictBudget} onChange={e => set({ ...draft, strictBudget: e.target.checked })}/>
        Chỉ hiện phòng trong mức dự toán
      </label>
      {draft.strictBudget && <p>Lọc theo tổng ước tính mỗi người. Phí dịch vụ thiếu giá chưa được cộng. Kiểm tra lại với chủ trọ.</p>}
      <fieldset><legend>Số người ở</legend>
        {[1,2,3,4].map(n => <button type="button" key={n} aria-pressed={draft.people === n}
          onClick={() => set({ ...draft, people: n })}>{n} người</button>)}
      </fieldset>
      <fieldset><legend>Điện dự kiến mỗi tháng</legend>
        {(Object.keys(USAGE_PRESETS) as UsageLevel[]).map(k => <button type="button" key={k}
          aria-pressed={draft.usage === k} onClick={() => set({ ...draft, usage: k })}>
          {USAGE_PRESETS[k].label}<small>{USAGE_PRESETS[k].baseKwh + (draft.people - 1) * 35} kWh</small></button>)}
      </fieldset>
      <label>Khu vực hoặc trường ưu tiên (tùy chọn)
        <input maxLength={80} placeholder="VD Cầu Giấy hoặc Phenikaa" value={draft.place}
          onChange={e => set({ ...draft, place: e.target.value })} />
      </label>
      <details><summary>Cách tính điểm và chi phí</summary>
        <p>Ngân sách chiếm 55 điểm, khớp cụm từ trong tên hoặc địa chỉ 20 điểm. Bỏ trống địa điểm thì ngân sách chiếm 75 điểm. Dư 30% ngân sách sẽ đạt tối đa điểm ngân sách. Vượt ngân sách 50% trở lên sẽ mất hết điểm ngân sách.</p>
        <p>Chủ đã xác thực cộng 10 điểm, đủ đơn giá cộng 10, đủ sức chứa đã công bố cộng 5. Phòng mẫu và phòng không đủ chỗ sẽ bị loại. Điểm địa điểm không đo khoảng cách.</p>
        <p>Nước 3 m³/người. Khi thiếu đơn giá, điện tạm tính 3.500 đ/kWh, nước 25.000 đ/m³. Dịch vụ chưa có giá được ghi riêng và chưa cộng vào tổng.</p>
      </details>
      <button className="btn btn-primary" disabled={!draft.budget}>Tìm phòng phù hợp</button>
    </form>
  </Sheet>;
}

export function MatchBanner({ profile, edit, clear, scope }: {
  profile: Preferences | null; edit: () => void; clear: () => void; scope: string;
}) {
  return <div className="tm-banner">
    <div><strong>Trozi Match</strong>
      <p>{profile ? [fmt(profile.budget) + '/người', profile.people + ' người', profile.strictBudget && 'Trong dự toán', profile.place, scope].filter(Boolean).join(' · ')
        : 'Tìm phòng vừa ngân sách, kể cả điện nước và dịch vụ.'}</p>
    </div>
    <button onClick={edit}><SlidersHorizontal size={15}/>{profile ? 'Điều chỉnh' : 'Thiết lập'}</button>
    {profile && <button aria-label="Tắt Trozi Match" onClick={clear}><X size={16}/></button>}
  </div>;
}

type Result = ReturnType<typeof matchRoom>;
const budgetText = (value: number) => value === 0 ? 'Vừa đủ' : (value < 0 ? 'Vượt ' : 'Dư ') + fmt(Math.abs(value));

export function MatchAction({ result, selected, toggle, name }: {
  result?: Result; selected: boolean; toggle: () => void; name: string;
}) {
  return <div className="tm-action">
    {result && <div className="tm-score">
      <strong>{result.score}/100</strong> <b>≈ {fmt(result.perPerson)}/người</b>
      <small data-over={result.balance < 0}>{result.provisional && 'Tạm tính · '}{budgetText(result.balance)} / tháng</small>
      {result.reason && <small>{result.reason}</small>}
    </div>}
    <button aria-label={'So sánh ' + name} aria-pressed={selected} onClick={toggle}>
      {selected ? <Check size={15}/> : <Columns2 size={15}/>}{selected ? 'Đã chọn' : 'So sánh'}
    </button>
  </div>;
}

export function Comparison({ ids, viewer, profile, toggle, close, edit, center }: {
  center?: Center; ids: number[]; viewer?: number; profile: Preferences | null; toggle: (id: number) => void; close: () => void; edit: () => void;
}) {
  const queries = useQueries({ queries: ids.map(id => ({ ...roomDetailOptions(id, viewer), retry: false, refetchInterval: 30000 })) });
  const p = profile ?? defaults;
  const items = queries.map(q => {
    if (q.isError || !q.data) return null;
    const r = q.data;
    return { r, m: matchRoom(r, p) };
  });
  type Item = NonNullable<typeof items[number]>;
  const comparable = items.every(item => item && !item.r.onHold && !item.m.unavailable && !item.m.provisional && item.r.maxCapacity);
  const lowest = comparable ? Math.min(...items.map(item => item!.m.perPerson)) : null;
  type Row = [string, (item: Item) => ReactNode];
  const rows: Row[] = [
    ['Tình trạng', ({ r, m }) => r.onHold ? <b>Đang có lượt giữ</b> : m.unavailable || 'Đang trống'],
    ...(center ? [['Đường thẳng đến ' + center.name, ({r}: Item) => distanceFrom(center,r)]] as Row[] : []),
    ['Đăng hoặc xác nhận lại', ({r}) => r.availabilityConfirmedAt || r.createdAt
      ? new Date(r.availabilityConfirmedAt || r.createdAt).toLocaleDateString('vi-VN') : 'Chưa rõ'],
    ['Đánh giá', ({r}) => r.ratingCount ? r.ratingAverage.toFixed(1) + ' ★ · ' + r.ratingCount + ' lượt' : 'Chưa có'],
    ['Trozi Match', ({ m }) => m.unavailable || (profile ? <><b>{m.score}/100</b><small>{m.reason}</small></> : 'Chưa thiết lập')],
    ['Mỗi người / tháng', ({ m }) => m.unavailable || <b>≈ {fmt(m.perPerson)}</b>],
    ...(lowest != null ? [['Chênh lệch / người', ({ m }: Item) => m.perPerson === lowest
      ? <b>Thấp nhất</b> : '+ ' + fmt(m.perPerson - lowest)]] as Row[] : []),
    ...(profile ? [['So với ngân sách', ({ m }: Item) => m.unavailable || <strong data-over={m.balance < 0}>{m.provisional && 'Tạm tính · '}{budgetText(m.balance)}</strong>]] as Row[] : []),
    ['Cả phòng / tháng', ({ m }) => '≈ ' + fmt(m.monthlyTotal)],
    ['Đơn giá còn thiếu', ({ r, m }) => [r.electricityPrice == null && 'điện (tạm tính)', r.waterPrice == null && 'nước (tạm tính)', m.missing && 'chưa cộng ' + m.missing].filter(Boolean).join(', ') || 'Đã đủ'],
    ['Tiền thuê', ({ r }) => fmt(r.price)],
    ['Điện dự kiến', ({ m }) => fmt(m.elecCost)],
    ['Nước dự kiến', ({ m }) => fmt(m.waterCost)],
    ['Internet', ({ r }) => r.internetPrice == null ? 'Chưa rõ' : fmt(r.internetPrice)],
    ['Vệ sinh/người', ({ r }) => r.cleaningFee == null ? 'Chưa rõ' : fmt(r.cleaningFee)],
    ['Gửi xe', ({ r }) => r.parkingFee == null ? 'Chưa rõ' : fmt(r.parkingFee)],
    ['Cọc', ({ r, m }) => r.depositAmount == null ? 'Tạm tính ' + fmt(m.deposit) : fmt(m.deposit)],
    ['Thuê tháng đầu + cọc', ({ r, m }) => (r.depositAmount == null ? '≈ ' : '') + fmt(m.moveInTotal)],
    ['Địa chỉ', ({ r }) => r.address],
    ['Diện tích', ({ r }) => r.area + ' m²'],
    ['Sức chứa', ({ r }) => r.maxCapacity ? r.maxCapacity + ' người' : 'Chưa rõ'],
    ['Chủ trọ', ({ r }) => r.landlordVerified ? 'Đã xác thực' : 'Chưa xác thực'],
    ['Tầng', ({r}) => r.floorNumber ?? 'Chưa rõ'],
    ['Tiện ích', ({ r }) => r.amenities?.map(a => a.amenityName).join(', ') || 'Chưa cập nhật'],
  ];
  return <Sheet title="So sánh phòng" close={close}>
    <div className="tm-summary">
      <span>{profile && fmt(p.budget) + '/người · '}{p.people} người · {USAGE_PRESETS[p.usage].baseKwh + (p.people - 1) * 35} kWh · {p.people * 3} m³ / tháng</span>
      <button onClick={edit}>Chỉnh dự toán</button>
    </div>
    <div className="tm-scroll" tabIndex={0}>
      <table style={{ minWidth: 82 + 122 * ids.length }}>
        <thead><tr><th>Tiêu chí</th>{ids.map((id,i) => {
          const item = items[i];
          return <th key={id}>
            <button aria-label={'Bỏ phòng ' + id} onClick={() => toggle(id)}><X size={16}/></button>
            {item ? <Link to={'/rooms/' + id}><div className="tm-photo"><RoomImageSlider images={item.r.images}/></div><span>{item.r.roomName}</span></Link>
              : queries[i].isError ? <button onClick={() => queries[i].refetch()}>Thử tải lại #{id}</button> : 'Đang tải…'}
          </th>;
        })}</tr></thead>
        <tbody>{rows.map(([label, render]) => <tr key={label}><th scope="row">{label}</th>
          {items.map((item,i) => <td key={ids[i]}>{item ? render(item) : '—'}</td>)}
        </tr>)}</tbody>
      </table>
    </div>
    <p className="tm-note">{ids.length > 2 && 'Vuốt ngang để xem thêm phòng. '}Ước tính theo tin đăng. Điện, nước thiếu giá tạm tính 3.500 đ/kWh và 25.000 đ/m³. Cọc chưa rõ tạm tính một tháng thuê. Xác nhận lại trước khi đặt cọc.</p>
  </Sheet>;
}
