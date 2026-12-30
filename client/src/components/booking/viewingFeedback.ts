export const feedbackLabels = {
  MATCHED_WAITING_CONTRACT: 'Phòng đúng mô tả — Đang trao đổi hoặc chờ hợp đồng',
  MISMATCH_OR_UNAVAILABLE: 'Phòng không đúng mô tả hoặc đã hết phòng — Đề nghị hoàn cọc',
  LANDLORD_FORCED_OFF_PLATFORM: 'Chủ trọ yêu cầu hoặc ép giao dịch ngoài sàn',
};
export type ViewingFeedback = keyof typeof feedbackLabels;
