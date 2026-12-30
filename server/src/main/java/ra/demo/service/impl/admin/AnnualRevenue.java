package ra.demo.service.impl.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ra.demo.model.entity.Invoice;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.model.enums.RequestStatus;
import ra.demo.repository.RentalRequestRepository.MonthlyDeposit;

/** Deposits follow the request creation month. First-invoice revenue follows the payment month. */
final class AnnualRevenue {
    private AnnualRevenue() {}

    record Month(String month, int monthNumber, long confirmedCount, double confirmedAmount,
                 long pendingCount, double pendingAmount, double commissionAmount, double netPlatformRevenue,
                 double tenantCashbackAmount, double grossCommissionAmount, double disbursedAmount, double totalAmount) {}

    private static final class Totals {
        long confirmedCount, pendingCount;
        double confirmed, pending, commission, cashback, disbursed;

        Month month(int number) {
            return new Month("Tháng " + number, number, confirmedCount, confirmed, pendingCount, pending,
                    commission, commission, cashback, commission + cashback, disbursed, confirmed + pending + commission);
        }
    }

    static Map<String, Object> summarize(List<MonthlyDeposit> deposits, List<Invoice> invoices) {
        var months = new Totals[12];
        Arrays.setAll(months, index -> new Totals());
        double holding = 0, refunded = 0;
        for (var group : deposits) {
            var row = months[group.getPeriod() - 1];
            switch (group.getStage()) {
                case DEPOSIT_CONFIRMED, DISBURSED -> {
                    row.confirmedCount += group.getEntries();
                    row.confirmed += group.getAmount();
                    if (group.getStage() == RequestStatus.DEPOSIT_CONFIRMED) holding += group.getAmount();
                }
                case DEPOSIT_SUBMITTED -> {
                    row.pendingCount += group.getEntries();
                    row.pending += group.getAmount();
                }
                case REFUNDED -> refunded += group.getAmount();
            }
        }
        for (var invoice : invoices) {
            if (invoice.getStatus() != InvoiceStatus.PAID) continue;
            var date = invoice.getPaidAt() != null ? invoice.getPaidAt() : invoice.getCreatedAt();
            var row = months[date.getMonthValue() - 1];
            row.commission += invoice.getNetPlatformRevenue();
            row.cashback += invoice.effectiveCashback();
            if (invoice.getPayoutStatus() != null && invoice.getPayoutStatus().paidToLandlord()
                    && invoice.getLandlordPayoutAmount() != null) {
                row.disbursed += invoice.getLandlordPayoutAmount();
            }
        }

        List<Month> breakdown = new ArrayList<>(12);
        long confirmedCount = 0, pendingCount = 0;
        double confirmed = 0, pending = 0;
        for (var row : months) {
            breakdown.add(row.month(breakdown.size() + 1));
            confirmedCount += row.confirmedCount;
            pendingCount += row.pendingCount;
            confirmed += row.confirmed;
            pending += row.pending;
        }
        var result = new HashMap<String, Object>();
        result.put("holdingDepositAmount", holding);
        result.put("pendingDepositAmount", pending);
        result.put("refundedDepositAmount", refunded);
        result.put("confirmedCount", confirmedCount);
        result.put("confirmedAmount", confirmed);
        result.put("pendingCount", pendingCount);
        result.put("pendingAmount", pending);
        result.put("totalViewingDepositVolume", confirmed + pending);
        result.put("monthlyBreakdown", breakdown);
        return result;
    }
}
