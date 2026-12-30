import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { Bell, CheckCircle2 } from 'lucide-react';
import { isAxiosError } from 'axios';
import api from '../../apis/axiosClient';
import { useAuth } from '../../store/AuthContext';
import './Discovery.css';

type Ticket = { roomId: number; roomName: string; position: number; notifiedAt: string | null };
const path = '/tenant/room-waits';

function useWaits() {
  const { user } = useAuth();
  const queryClient = useQueryClient();
  const queryKey = ['portal', 'requests', 'room-waits', user?.id];
  const query = useQuery({
    queryKey, enabled: user?.role === 'TENANT', staleTime: 0, gcTime: 0, refetchInterval: 60000,
    queryFn: async ({signal}) => (await api.get<Ticket[]>(path, {signal})).data,
  });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const change = async (id: number, leave: boolean) => {
    setBusy(true); setError('');
    try {
      const url = path + '/' + id;
      if (leave) await api.delete(url);
      else await api.put(url);
      await query.refetch();
    } catch (e) {
      setError(isAxiosError(e) && e.response?.data?.message || 'Không cập nhật được. Vui lòng thử lại.');
      await queryClient.invalidateQueries({queryKey:['rooms']});
    } finally { setBusy(false); }
  };
  return { query, busy, change, error, user };
}

const label = (row: Ticket) => row.notifiedAt ? 'Đã báo mở lại' : 'Số thứ tự ' + row.position;

export function RoomWait({ id }: { id: number }) {
  const { query, busy, change, error, user } = useWaits();
  const row = query.data?.find(item => item.roomId === id);
  return <div className="discovery-wait" id="room-wait">
    <strong><Bell size={17}/> {row ? label(row) : 'Phòng đang có lượt giữ'}</strong>
    <p>Trozi báo khi phòng mở lại, lần lượt cách nhau 15 phút. Chờ miễn phí tối đa 30 ngày. Bạn chưa giữ chỗ và không cần chuyển tiền.</p>
    {!user ? <Link className="btn btn-primary" to={'/login?room=' + id}>Đăng nhập để chờ phòng</Link>
      : query.isError ? <button className="btn btn-outline" onClick={() => query.refetch()}>Tải lại danh sách chờ</button>
      : <button className={'btn ' + (row ? 'btn-outline' : 'btn-primary')} disabled={busy || query.isPending}
        onClick={() => change(id,Boolean(row))}>{row ? 'Rời danh sách chờ' : 'Tham gia danh sách chờ'}</button>}
    {error && <small role="alert">{error}</small>}
    {user && <Link to="/tenant/requests">Xem lịch hẹn và phòng đang chờ</Link>}
  </div>;
}

export function MyWaits() {
  const { query, busy, change, error } = useWaits();
  if (query.isError) return <button className="btn btn-outline btn-sm" onClick={() => query.refetch()}>Tải lại phòng đang chờ</button>;
  if (!query.data?.length) return null;
  return <section className="discovery-wait" aria-label="Phòng đang chờ">
    <strong><Bell size={16}/> Phòng đang chờ ({query.data.length})</strong>
    {query.data.map(row => <div key={row.roomId} className="discovery-wait-row">
      <Link to={'/rooms/' + row.roomId}>{row.roomName}</Link>
      <span>{label(row)}</span>
      <button className="btn btn-outline btn-sm" disabled={busy} onClick={() => change(row.roomId,true)}>Rời danh sách</button>
    </div>)}
    {error && <small role="alert">{error}</small>}
  </section>;
}

export function ConfirmAvailable({ id, confirmedAt }: { id: number; confirmedAt?: string }) {
  const { showToast } = useAuth();
  const [busy,setBusy] = useState(false);
  const cache = useQueryClient();
  const confirm = async () => {
    setBusy(true);
    try {
      await api.put('/landlord/rooms/' + id + '/availability');
      showToast('Đã xác nhận phòng còn trống.', 'success');
      await Promise.all([cache.invalidateQueries({queryKey:['rooms']}), cache.invalidateQueries({queryKey:['portal','rooms']})]);
    } catch (e) {
      showToast(isAxiosError(e) && e.response?.data?.message || 'Không thể xác nhận phòng.', 'error');
    } finally { setBusy(false); }
  };
  return <div className="confirm-vacancy">
    {confirmedAt && <small>Đã xác nhận {new Date(confirmedAt).toLocaleDateString('vi-VN')}</small>}
    <button type="button" onClick={confirm} disabled={busy} className="btn btn-outline btn-sm"
    aria-label="Xác nhận còn phòng" title="Xác nhận còn phòng"><CheckCircle2 size={16}/> Xác nhận còn phòng</button>
  </div>;
}
