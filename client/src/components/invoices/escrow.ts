export const payoutLabels: Record<string, string> = {
  WAITING_CHECKIN: 'Sàn giữ tiền chờ nhận phòng',
  READY_FOR_DISBURSEMENT: 'Đủ điều kiện giải ngân',
  DISPUTED: 'Đang giữ tiền do tranh chấp',
  DISBURSED: 'Đã giải ngân',
  REFUNDED: 'Đã hoàn toàn bộ',
  PARTIALLY_REFUNDED: 'Đã hoàn một phần',
};

export interface EscrowFields {
  id: number;
  status: string;
  payoutStatus: string;
  contractId?: number;
  totalAmount?: number;
  viewingDepositCredit?: number;
  payoutBlocked?: boolean;
  contractStartDate?: string;
  earlyPaymentWarning?: boolean;
  disbursementUnlockAt?: string;
  slaDeadlineAt?: string;
  disputeReason?: string;
  settlementNote?: string;
  cancelledBeforeStart?: boolean;
  canRefundBeforeStart?: boolean;
  refundAmount?: number;
}

export function localTime(value?: string) {
  return value ? new Date(value).toLocaleString('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh', dateStyle: 'short', timeStyle: 'short',
  }) : '—';
}

export type FirstInvoice = EscrowFields & {
  viewingRequestId?:number; contractId:number; roomName:string; tenantName:string; landlordName:string;
  totalAmount:number; viewingDepositCredit:number; platformCommissionRate:number;
  platformCommissionAmount:number; landlordPayoutAmount:number;
  tenantCashbackAmount:number; netPlatformRevenue:number;
  landlordBankName:string; landlordBankAccount:string; landlordBankAccountName:string;
};

export type SubmitSettlement = (url: string, message: string, body?: Record<string, unknown>) => Promise<boolean>;

export function byDeadline(a: EscrowFields, b: EscrowFields) {
  const deadline = (i: EscrowFields) => i.payoutStatus === 'DISPUTED' && i.slaDeadlineAt
    ? Date.parse(i.slaDeadlineAt) : Number.MAX_SAFE_INTEGER;
  return deadline(a) - deadline(b);
}
