// The wallet keeps DEPOSIT_CONFIRMED until the refund is complete.
// Only the appointment is cancelled at this point.
export function bookingStatus(row: { status: string; landlordCancelledAt?: string }) {
  return row.landlordCancelledAt && row.status === 'DEPOSIT_CONFIRMED' ? 'CANCELLED' : row.status;
}

export const requestStatuses = {
  PENDING: 'Chờ duyệt', ACCEPTED: 'Chủ trọ đồng ý', REJECTED: 'Từ chối',
  DISBURSED:'Đã gộp vào kỳ đầu', REFUNDED:'Đã hoàn cọc', DEPOSIT_SUBMITTED: 'Đã gửi cọc', DEPOSIT_CONFIRMED: 'Đã cọc giữ phòng', CANCELLED: 'Đã hủy',
};
