import { useQuery } from '@tanstack/react-query';
import { History, RefreshCw } from 'lucide-react';
import api from '../../apis/axiosClient';
import { useAuth } from '../../store/AuthContext';
import './BookingHistory.css';

const titles: Record<string, string> = {
  VIEWING_REQUESTED: 'Gửi lịch xem phòng', HOLD_REQUESTED: 'Yêu cầu giữ phòng trực tiếp',
  VIEWING_APPROVED: 'Duyệt lịch xem', RESCHEDULED: 'Đề nghị đổi giờ xem',
  INTERESTED: 'Muốn thuê sau khi xem', HOLD_APPROVED: 'Duyệt giữ phòng',
  REJECTED: 'Từ chối yêu cầu', CANCELLED: 'Hủy yêu cầu',
  APPROVAL_EXPIRED: 'Hết thời gian chờ duyệt', PAYMENT_EXPIRED: 'Mã chuyển cọc hết hạn',
  TRANSFER_REPORTED: 'Báo đã chuyển cọc', TRANSFER_MISSING: 'Chưa nhận được tiền',
  DEPOSIT_CONFIRMED: 'Xác nhận đã nhận cọc', ROOM_TAKEN: 'Phòng đã có khách khác',
  REVIEW_REQUESTED: 'Đề nghị xem xét hoàn cọc', SIGNING_EXPIRED: 'Hết hạn ký, chờ đối soát',
  SIGNING_RESUMED: 'Gia hạn ký hợp đồng', OWNER_CANCELLED: 'Hủy lịch có cọc, chờ Sàn hoàn tiền',
  CREDIT_APPLIED: 'Trừ cọc vào hóa đơn kỳ đầu', CREDIT_REVERSED: 'Tách cọc khỏi hóa đơn, chờ đối soát',
  CREDIT_SETTLED: 'Đã thanh toán hóa đơn kỳ đầu', REFUNDED: 'Đã hoàn cọc',
};
const actor: Record<string,string> = { TENANT: 'Người thuê', LANDLORD: 'Chủ trọ', ADMIN: 'Quản trị viên', SYSTEM: 'Hệ thống' };
const deadlines: Record<string,string> = {
  VIEWING_REQUESTED: 'Hạn duyệt', HOLD_REQUESTED: 'Hạn duyệt', RESCHEDULED: 'Hạn duyệt',
  HOLD_APPROVED: 'Hạn chuyển cọc', DEPOSIT_CONFIRMED: 'Hạn ký', SIGNING_RESUMED: 'Hạn ký mới',
};
const vietnam = new Intl.DateTimeFormat('vi-VN', {
  timeZone: 'Asia/Ho_Chi_Minh', day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
});
interface Entry {
  id: number;
  kind: string;
  actor: string;
  occurredAt: string;
  reason?: string;
  viewingAt?: string;
  stageDeadline?: string;
}
interface Timeline { complete: boolean; entries: Entry[] }
function date(value: string) {
  const time = Date.parse(value);
  return Number.isFinite(time) ? vietnam.format(time) : 'Chưa có thời gian';
}

export function BookingHistory({ id }: { id: number }) {
  const { user } = useAuth();
  const query = useQuery({
    queryKey: ['portal', 'requests', user?.id, 'history', id],
    queryFn: ({ signal }) => api.get<Timeline>('/rental-requests/' + id + '/history', { signal }).then(r => r.data),
    staleTime: 0, gcTime: 0, refetchOnWindowFocus: true,
  });
  const rows = query.data?.entries;
  return <section className="booking-trail" aria-label="Lịch sử đặt phòng">
    <div className="booking-trail-heading">
      <h4><History size={17}/> Lịch sử đặt phòng · LH{id}</h4>
      <button type="button" aria-label="Tải lại lịch sử" onClick={() => query.refetch()} disabled={query.isFetching}>
        <RefreshCw size={16} className={query.isFetching ? 'ui-spin' : ''}/>
      </button>
    </div>
    {query.isPending ? <p role="status">Đang tải lịch sử…</p> : query.isError ?
      <p role="alert">Không tải được lịch sử. Hãy thử tải lại.</p> : <>
      {!query.data?.complete && <p>Lịch này được tạo trước khi có lịch sử. Một số mốc chưa được ghi nhận.</p>}
      {Array.isArray(rows) && rows.length > 0 && <>
        <p>Mới nhất trước · Giờ Việt Nam</p>
        <ol>
          {rows.map(row => <li key={row.id}>
            <strong>{titles[row.kind] ?? 'Cập nhật lịch hẹn'}</strong>
            <div>{actor[row.actor] ?? 'Trozi'} · <time dateTime={row.occurredAt}>{date(row.occurredAt)}</time></div>
            {row.viewingAt && ['VIEWING_REQUESTED','RESCHEDULED','VIEWING_APPROVED'].includes(row.kind) &&
              <div>Giờ xem · {date(row.viewingAt)}</div>}
            {row.stageDeadline && deadlines[row.kind] && <div>{deadlines[row.kind]} · {date(row.stageDeadline)}</div>}
            {row.reason && <blockquote>{row.reason}</blockquote>}
          </li>)}
        </ol>
      </>}
    </>}
  </section>;
}
