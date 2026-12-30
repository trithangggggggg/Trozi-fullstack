import './TrustAndSuggestions.css';

interface Rate { hits: number; total: number }
export interface Activity { responses: Rate; cancellations: Rate; refunds: Rate }

function RateLine({ label, rate }: { label: string; rate: Rate }) {
  return <div>
    <dt>{label}</dt>
    <dd>{rate?.total > 0 ? <>
      <strong>{(100 * rate.hits / rate.total).toLocaleString('vi-VN', { maximumFractionDigits: 1 })}%</strong>
      {' '}<span>({rate.hits}/{rate.total})</span>
    </> : 'Chưa có dữ liệu'}</dd>
  </div>;
}

export function OwnerActivity({ data }: { data?: Activity }) {
  if (!data) return null;
  return <section className="owner-activity" aria-label="Hoạt động của chủ trọ">
    <strong>Hoạt động trong 90 ngày</strong>
    <dl>
      <RateLine label="Phản hồi trong 24 giờ" rate={data.responses}/>
      <RateLine label="Chủ trọ hủy lịch có cọc" rate={data.cancellations}/>
      <RateLine label="Sàn hoàn cọc trong 7 ngày" rate={data.refunds}/>
    </dl>
    <details><summary>Cách tính các tỷ lệ</summary>
      <p>Mỗi yêu cầu chỉ tính lần duyệt, từ chối hoặc hết hạn đầu tiên. Tỷ lệ hủy tính trên các lịch đã xác nhận cọc.</p>
      <p>Mốc 7 ngày tính từ ngày trả phòng, chỉ xét các khoản cần hoàn đã qua đủ 7 ngày. Kết quả còn phụ thuộc vào đối soát của Sàn và tranh chấp. Đây là mốc tham khảo.</p>
    </details>
  </section>;
}

export function VerifiedStay() {
  return <span className="verified-stay" title="Hợp đồng đã kết thúc và có bằng chứng nhận phòng hoặc thực thuê">Đã xác minh thuê</span>;
}
