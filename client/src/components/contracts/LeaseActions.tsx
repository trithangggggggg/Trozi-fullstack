import { useRef, useState, type FormEvent } from 'react';
import { createPortal } from 'react-dom';
import { useQuery } from '@tanstack/react-query';
import { ClipboardList, Printer, X } from 'lucide-react';
import axios from 'axios';
import api from '../../apis/axiosClient';
import { useAuth } from '../../store/AuthContext';
import { printElement } from '../../utils/printElement';
import './LeaseActions.css';

const names = { RENEW: 'Gia hạn', NOTICE: 'Hẹn trả phòng', CANCEL_NOTICE: 'Hủy lịch trả phòng', MOVE_IN: 'Biên bản nhận phòng', MOVE_OUT: 'Biên bản trả phòng' };
const states = { PENDING: 'Chờ phản hồi', ACCEPTED: 'Đã xác nhận', REJECTED: 'Đã từ chối', WITHDRAWN: 'Đã rút' };
type Kind = keyof typeof names;
type Decision = Exclude<keyof typeof states, 'PENDING'>;
type Contract = {
  id: number; roomName: string; landlordName: string; tenantName: string; startDate: string; endDate: string;
  monthlyRent?: number; status: string; returnedOn?: string; agreedMoveOut?: string; originalEndDate?: string;
  pendingLeaseAction?: Kind; settlementReference?: string; settlementDecisionNote?: string; depositCustodyStatus?: string;
  settlementDeductionAmount?: number; settlementRefundAmount?: number; settlementReason?: string;
  settlementTenantNote?: string; heldDepositAmount?: number;
};
type Entry = {
  id: number; kind: Kind; state: keyof typeof states; byOwner: boolean; createdAt: string;
  previousEnd: string; effectiveDate: string; notes: string; inventory?: string; keyCount?: number;
  electricity?: number; water?: number; photoCount: number; decidedAt?: string; response?: string;
};
type History = { today: string; entries: Entry[]; unpaid: number; pending: number;
  electricity?: number; water?: number; firstSettled: boolean };
const date = (v?: string) => v ? v.split('-').reverse().join('/') : '—';
const stamp = (v: string) => new Date(v).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' });
const money = (v?: number) => (v ?? 0).toLocaleString('vi-VN') + ' đ';

async function preparePhotos(files: File[]) {
  if (files.length > 4) throw new Error('Chọn tối đa 4 ảnh.');
  const result: string[] = [];
  for (const file of files) {
    if (!['image/png','image/jpeg','image/webp'].includes(file.type) || file.size > 10_000_000)
      throw new Error('Chọn ảnh JPG, PNG hoặc WebP dưới 10 MB mỗi ảnh.');
    const bitmap = await createImageBitmap(file);
    try {
      const size = Math.min(1, 1280 / Math.max(bitmap.width, bitmap.height));
      const canvas = document.createElement('canvas');
      canvas.width = Math.round(bitmap.width * size);
      canvas.height = Math.round(bitmap.height * size);
      if (Math.min(canvas.width, canvas.height) < 100) throw new Error('Ảnh quá nhỏ hoặc quá hẹp.');
      const ctx = canvas.getContext('2d');
      if (!ctx) throw new Error('Không thể xử lý ảnh.');
      ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height);
      result.push(canvas.toDataURL('image/jpeg', .8).split(',')[1]);
    } finally { bitmap.close(); }
  }
  return result;
}

function RecordCard({ entry: e, contract: c }: { entry: Entry; contract: Contract }) {
  const [pictures, setPictures] = useState<string[]>([]);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const paper = useRef<HTMLDivElement>(null);
  const party = e.byOwner ? c.landlordName : c.tenantName;
  const other = e.byOwner ? c.tenantName : c.landlordName;
  const load = async () => {
    setBusy(true);
    try {
      setPictures((await api.get<string[]>('/v1/contracts/' + c.id + '/lease/' + e.id + '/photos')).data);
      setFailed(false);
    } catch { setFailed(true); }
    finally { setBusy(false); }
  };
  return <article className="lease-entry">
    <div ref={paper}>
      <h4>{names[e.kind]} · {states[e.state]}</h4>
      <p>HĐ #{c.id} · {c.roomName} · {c.landlordName} / {c.tenantName}</p>
      <p>{e.kind === 'RENEW' ? 'Gia hạn từ mốc ' + date(e.previousEnd) + ' đến ' : 'Ngày '}{date(e.effectiveDate)}</p>
      {e.kind === 'RENEW' && <p>Giữ nguyên tiền thuê{c.monthlyRent != null && ' ' + money(c.monthlyRent) + '/tháng'}, tiền cọc và các điều khoản khác.</p>}
      {e.keyCount != null && <>
        <p>Điện {e.electricity} kWh · Nước {e.water} m³ · {e.keyCount} chìa khóa</p>
        <p>Tài sản · {e.inventory}</p>
      </>}
      {e.notes && <p>{e.notes}</p>}
      <small>{party} gửi lúc {stamp(e.createdAt)}</small>
      {e.decidedAt && <small>{e.state === 'WITHDRAWN' ? party : other} · {states[e.state]} lúc {stamp(e.decidedAt)}</small>}
      {e.response && <p>Phản hồi · {e.response}</p>}
      <div className="lease-photos">{pictures.map((photo,i) =>
        <img key={i} alt={'Ảnh bàn giao ' + (i + 1)} style={{maxWidth:'100%'}} src={'data:image/jpeg;base64,' + photo}/>)}</div>
    </div>
    {e.photoCount > 0 && !pictures.length ?
      <button type="button" className="btn btn-outline btn-sm" disabled={busy} onClick={load}>
        {failed ? 'Tải lại ảnh' : 'Xem ' + e.photoCount + ' ảnh bàn giao'}
      </button> :
      <button type="button" className="btn btn-outline btn-sm" onClick={() => printElement(paper.current, names[e.kind] + ' #' + c.id)}>
        <Printer size={14}/> In bản ghi
      </button>}
  </article>;
}

export function LeaseActions({ contract: c, admin = false }: { contract: Contract; admin?: boolean }) {
  const [open, setOpen] = useState(false);
  if (!admin && !['ACTIVE','EXPIRED'].includes(c.status) && !c.returnedOn && !c.originalEndDate && !c.settlementReference) return null;
  return <>
    <button type="button" className="btn btn-outline btn-sm" onClick={() => setOpen(true)}>
      <ClipboardList size={14}/>{admin || c.returnedOn ? 'Hồ sơ bàn giao' : c.pendingLeaseAction ?
        names[c.pendingLeaseAction] + ' · Chờ phản hồi' : 'Gia hạn / Bàn giao'}
    </button>
    {open && <LeaseDialog contract={c} admin={admin} close={() => setOpen(false)}/>}
  </>;
}

function LeaseDialog({ contract: c, admin, close }: { contract: Contract; admin: boolean; close: () => void }) {
  const { user, showToast } = useAuth();
  const owner = user?.role === 'LANDLORD';
  const url = '/v1/contracts/' + c.id + '/lease';
  const history = useQuery({
    queryKey: ['portal','contracts',user?.id,url], gcTime: 0, refetchOnMount: 'always', retry: false,
    queryFn: ({signal}) => api.get<History>(url,{signal}).then(r => r.data),
  });
  const data = history.data;
  const pending = data?.entries.find(e => e.state === 'PENDING');
  const [kind, setKind] = useState<Kind>();
  const [review, setReview] = useState<{ id: number; state: Decision }>();
  const decision = review && review.id === pending?.id ? review.state : undefined;
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const locked = useRef(false);
  const dirty = useRef(false);
  const isReport = kind === 'MOVE_IN' || kind === 'MOVE_OUT';
  const active = c.status === 'ACTIVE' && !!data && c.endDate >= data.today;
  const dismiss = () => {
    if (!locked.current && (!dirty.current || window.confirm('Bỏ nội dung chưa gửi?'))) close();
  };
  const select = (k?: Kind, d?: Decision) => {
    setKind(k); setReview(d && pending ? { id: pending.id, state: d } : undefined); setError(''); dirty.current = false;
  };
  const submit = async (ev: FormEvent<HTMLFormElement>) => {
    ev.preventDefault();
    if (locked.current) return;
    const form = new FormData(ev.currentTarget);
    locked.current = true;
    setBusy(true); setError('');
    try {
      if (decision && pending) {
        await api.put(url + '/' + pending.id, { state: decision, response: form.get('response') });
      } else if (kind) {
        const files = form.getAll('images').filter((f): f is File => f instanceof File && f.size > 0);
        await api.post(url, {
          kind, effectiveDate: kind === 'CANCEL_NOTICE' ? c.agreedMoveOut : form.get('effectiveDate'), notes: form.get('notes'),
          ...(isReport ? { inventory: form.get('inventory'), keyCount: Number(form.get('keyCount')),
            electricity: Number(form.get('electricity')), water: Number(form.get('water')),
            photos: await preparePhotos(files) } : {}),
        });
      } else return;
      showToast(decision ? states[decision] : 'Đã gửi đề xuất cho bên còn lại.', 'success');
      close();
    } catch (e) {
      setError(axios.isAxiosError(e) ? e.response?.data?.message || 'Không thể lưu. Kiểm tra kết nối rồi thử lại.'
        : e instanceof Error ? e.message : 'Không thể đọc ảnh.');
      if (axios.isAxiosError(e) && e.response?.status === 409) void history.refetch();
    } finally { locked.current = false; setBusy(false); }
  };
  return createPortal(<div className="modal-overlay trozi-dialog" onClick={e => {
    e.stopPropagation(); if (e.target === e.currentTarget) dismiss();
  }}>
    <section className="modal-content lease-dialog" data-size="wide" role="dialog" aria-modal="true" aria-label="Hồ sơ thuê phòng">
      <header className="modal-header"><div><small>Hợp đồng #{c.id}</small><h3>{c.roomName}</h3></div>
        <button type="button" className="close-btn" aria-label="Đóng" disabled={busy} onClick={dismiss}><X size={18}/></button>
      </header>
      <div className="modal-body">
        {history.isPending ? <p>Đang tải hồ sơ…</p> : !data || history.isError ?
          <button className="btn btn-outline" onClick={() => history.refetch()}>Tải lại hồ sơ</button> : <>
          <div className="lease-summary">
            <strong>{date(c.startDate)} – {date(c.endDate)}</strong>
            {c.originalEndDate && <small>Hạn ban đầu {date(c.originalEndDate)}</small>}
            {c.returnedOn ? <p>Đã trả phòng ngày {date(c.returnedOn)}</p> :
              c.agreedMoveOut && <p>Hẹn trả ngày {date(c.agreedMoveOut)} · Chưa xác nhận bàn giao</p>}
            <p>Chưa thu {money(data.unpaid)} · Chờ đối soát {money(data.pending)}</p>
            {(data.unpaid > 0 || data.pending > 0) && <small>Kiểm tra mục Hóa đơn. Các khoản này không tự trừ vào tiền cọc.</small>}
            {c.depositCustodyStatus === 'HELD_BY_PLATFORM' && <p>Sàn giữ cọc {money(c.heldDepositAmount)}</p>}
            {c.settlementReference && <p>Biên nhận {c.settlementReference} · Hoàn khách {money(c.settlementRefundAmount)} · Trả chủ {money(c.settlementDeductionAmount)}</p>}
            {!c.settlementReference && ['SETTLEMENT_PROPOSED','DISPUTED','READY_TO_RELEASE'].includes(c.depositCustodyStatus ?? '') &&
              <p>Dự kiến hoàn khách {money(c.settlementRefundAmount)} · Khấu trừ {money(c.settlementDeductionAmount)}</p>}
            {c.settlementReason && <small>Đề xuất chủ trọ · {c.settlementReason}</small>}
            {c.settlementDecisionNote && <small>Kết luận của Sàn · {c.settlementDecisionNote}</small>}
            {c.settlementTenantNote && <small>Ý kiến khách · {c.settlementTenantNote}</small>}
          </div>
          {pending && <RecordCard key={pending.id} entry={pending} contract={c}/>}
          {!admin && !c.returnedOn && !kind && !decision && <>
            {pending ? pending.byOwner === owner ?
              <button className="btn btn-outline" onClick={() => select(undefined,'WITHDRAWN')}>Rút đề xuất</button> :
              <div className="lease-buttons">
                <button className="btn btn-primary" disabled={pending.kind==='MOVE_OUT' && data.pending>0}
                  onClick={() => select(undefined,'ACCEPTED')}>Đồng ý</button>
                <button className="btn btn-outline" onClick={() => select(undefined,'REJECTED')}>Từ chối</button>
              </div> : <>
              <div className="lease-buttons">
                {active && !c.agreedMoveOut && <button className="btn btn-outline" onClick={() => select('RENEW')}>Gia hạn</button>}
                <button className="btn btn-outline" onClick={() => select('NOTICE')}>{c.agreedMoveOut ? 'Đổi lịch trả phòng' : 'Hẹn trả phòng'}</button>
                {c.agreedMoveOut && <button className="btn btn-outline" onClick={() => select('CANCEL_NOTICE')}>Hủy lịch trả phòng</button>}
                {owner && data.today >= c.startDate && <>
                  {active && !data.entries.some(e => e.kind === 'MOVE_IN' && e.state === 'ACCEPTED') &&
                    <button className="btn btn-outline" onClick={() => select('MOVE_IN')}>Lập biên bản nhận phòng</button>}
                  <button className="btn btn-primary" disabled={!data.firstSettled}
                    onClick={() => select('MOVE_OUT')}>Lập biên bản trả phòng</button>
                </>}
              </div>
              {!data.firstSettled && <small>Hãy kiểm tra hóa đơn kỳ đầu. Chỉ lập biên bản trả phòng khi Sàn đã đối soát và giải ngân.</small>}
              <small>Chủ trọ lập biên bản, người thuê xác nhận sau khi kiểm tra. Lịch hẹn không tự kết thúc hợp đồng.</small>
            </>}
          </>}
          {(kind || (decision && pending)) && <form key={kind ?? decision} onSubmit={submit} onChange={() => {dirty.current = true;}}>
            <fieldset disabled={busy}>
              {kind && <>
                <h4>{names[kind]}</h4>
                {kind === 'RENEW' && <p>Giữ nguyên đơn giá và tiền cọc. Khi hai bên đồng ý, kỳ cuối đang tính dở sẽ được kéo dài trong phạm vi tháng thuê đó, không thu thêm tiền phòng cho cùng kỳ.</p>}
                {kind === 'CANCEL_NOTICE' ? <p>Đề nghị hủy lịch trả ngày {date(c.agreedMoveOut)}. Lịch này vẫn có hiệu lực đến khi bên còn lại đồng ý.</p> :
                <label>{kind === 'RENEW' ? 'Gia hạn đến ngày' : kind === 'NOTICE' ? 'Ngày hẹn trả phòng' : 'Ngày bàn giao thực tế'}
                  <input type="date" className="input-control" name="effectiveDate" required
                    defaultValue={kind === 'RENEW' ? '' : kind === 'NOTICE' && c.startDate > data.today ? c.startDate : data.today}
                    min={kind === 'RENEW' ? new Date(Date.parse(c.endDate) + 86400000).toISOString().slice(0,10) : kind === 'NOTICE' && data.today > c.startDate ? data.today : c.startDate}
                    max={isReport ? data.today : kind === 'NOTICE' && active ? c.endDate : '2100-12-31'} />
                </label>}
                {isReport && <>
                  {kind === 'MOVE_OUT' && <>
                    <p>Chốt các khoản cuối kỳ và xử lý hóa đơn bắt đầu sau ngày trả phòng trước khi gửi. Xác nhận trả phòng sẽ kết thúc hợp đồng và tạm ẩn phòng. Tiền cọc được xử lý riêng.</p>
                    {data.electricity != null && <small>Mốc gần nhất · Điện {data.electricity} kWh · Nước {data.water} m³</small>}
                  </>}
                  <div className="lease-fields">
                    <label>Điện (kWh)<input type="number" className="input-control" name="electricity" required min="0" step="0.001"/></label>
                    <label>Nước (m³)<input type="number" className="input-control" name="water" required min="0" step="0.001"/></label>
                    <label>Số chìa khóa<input type="number" className="input-control" name="keyCount" required min="0" max="100"/></label>
                  </div>
                  <label>Tài sản bàn giao<textarea name="inventory" className="input-control" required maxLength={1000} rows={2}/></label>
                  <label>Ảnh hiện trạng (tối đa 4 ảnh)<input type="file" name="images" accept="image/jpeg,image/png,image/webp" multiple/></label>
                </>}
                <label>{isReport ? 'Tình trạng phòng' : 'Ghi chú'}<textarea className="input-control" name="notes" required={isReport} maxLength={1500} rows={3}/></label>
              </>}
              {decision && <>
                <strong>{decision === 'ACCEPTED' ? 'Xác nhận đồng ý' : decision === 'WITHDRAWN' ? 'Xác nhận rút đề xuất' : 'Từ chối đề xuất'}</strong>
                {pending?.kind === 'MOVE_OUT' && decision === 'ACCEPTED' &&
                  <p>Chỉ đồng ý nếu đã trả phòng và kiểm tra chỉ số, tài sản. Hợp đồng sẽ kết thúc. Việc hoàn cọc được xử lý riêng.</p>}
                <label>{decision === 'REJECTED' ? 'Lý do từ chối' : 'Phản hồi (tùy chọn)'}
                  <textarea className="input-control" name="response" required={decision==='REJECTED'} maxLength={500} rows={2}/></label>
              </>}
              <div className="lease-buttons">
                <button className="btn btn-outline" type="button" onClick={() => select()}>Quay lại</button>
                <button className="btn btn-primary" type="submit">{busy ? 'Đang lưu…' : decision ? 'Xác nhận' : 'Gửi đề xuất'}</button>
              </div>
            </fieldset>
          </form>}
          {error && <p className="field-error" role="alert">{error}</p>}
          <h4>Lịch sử hợp đồng</h4>
          {data.entries.every(e => e.state === 'PENDING') && <small>Chưa có bản ghi đã xử lý.</small>}
          {data.entries.filter(e => e.state!=='PENDING').map(e => <RecordCard key={e.id} entry={e} contract={c}/>)}
        </>}
      </div>
    </section>
  </div>,document.body);
}
