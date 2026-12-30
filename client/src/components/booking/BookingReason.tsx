import './BookingHistory.css';

export function BookingReason({ required = false }: { required?: boolean }) {
  return <label className="booking-reason">
    <span>Lý do{required ? ' *' : ' (không bắt buộc)'}</span>
    <textarea className="input-control" name="reason" aria-label="Lý do" rows={3} maxLength={240} required={required}
      placeholder="Ghi ngắn gọn để bên còn lại biết lý do"/>
    <small>Hai bên và quản trị viên có thể đọc. Không ghi thông tin liên hệ hoặc tài khoản ngân hàng.</small>
  </label>;
}
