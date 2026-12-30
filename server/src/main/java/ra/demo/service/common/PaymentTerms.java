package ra.demo.service.common;

import java.time.LocalDate;
import org.springframework.util.StringUtils;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;

/**
 * Portfolio edition payment terms using a flat demonstration service fee rate.
 */
public final class PaymentTerms {
    public static final java.time.ZoneId ZONE = java.time.ZoneId.of("Asia/Ho_Chi_Minh");
    public static final double STANDARD_DEMO_FEE_RATE = 0.05;

    private PaymentTerms() {}

    public static void requireVersion(Invoice invoice, Long expected) {
        if (expected != null && expected != invoice.getVersion()) {
            throw new CustomException("Hóa đơn đã thay đổi. Hãy kiểm tra lại số tiền và trạng thái trước khi tiếp tục.", 409);
        }
    }

    public static void requireBank(User owner) {
        if (!StringUtils.hasText(owner.getBankName()) || !StringUtils.hasText(owner.getBankAccountNumber())
                || !StringUtils.hasText(owner.getBankAccountName())) {
            throw new CustomException("Vui lòng cập nhật thông tin tài khoản ngân hàng trong Hồ sơ cá nhân trước khi tạo hợp đồng/hóa đơn.", 400);
        }
    }

    public static double rate(LocalDate start, LocalDate end) {
        return STANDARD_DEMO_FEE_RATE;
    }

    public static double rate(LocalDate start, LocalDate end, boolean commercial) {
        return STANDARD_DEMO_FEE_RATE;
    }

    public static void firstInvoice(Invoice invoice, RentalRequest request, double fallback) {
        Contract contract = invoice.getContract();
        double rent = contract.getMonthlyRent();
        double credit = request == null ? 0 : request.getDepositAmount() == null ? fallback : request.getDepositAmount();
        double deposit = Math.max(0, (contract.getDepositAmount() == null ? 0 : contract.getDepositAmount()) - credit);
        double rate = rate(contract.getStartDate(), contract.getEndDate(), contract.isCommercialFeesEnabled());
        double commission = Math.round(rent * rate);
        invoice.setIsFirstInvoice(true);
        invoice.setPaymentRecipient("PLATFORM");
        invoice.setViewingRequestId(request == null ? null : request.getId());
        invoice.setViewingDepositCredit(credit);
        invoice.setRoomFee(rent);
        invoice.setDepositFee(deposit);
        invoice.setTotalAmount(deposit + rent);
        invoice.setPlatformCommissionRate(rate);
        invoice.setPlatformCommissionAmount(commission);
        invoice.setLandlordPayoutAmount(Math.max(0, rent - commission));
        invoice.setPayoutStatus(ra.demo.model.enums.PayoutStatus.PENDING);
    }
}
