package ra.demo.service.common;

import java.time.LocalDate;
import java.time.YearMonth;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Invoice;
import ra.demo.model.enums.InvoiceStatus;

/** Inclusive invoice dates. Each boundary is anchored to the original contract day. */
public record BillingPeriod(LocalDate start, LocalDate end) {
    public static LocalDate boundary(YearMonth month, LocalDate contractStart) {
        return month.atDay(Math.min(month.lengthOfMonth(), contractStart.getDayOfMonth()));
    }

    public static LocalDate startOf(Invoice invoice) {
        if (invoice.getBillingStartDate() != null) return invoice.getBillingStartDate();
        return boundary(YearMonth.of(invoice.getYear(), invoice.getMonth()), invoice.getContract().getStartDate());
    }

    // The signed renewal covers the rest of the monthly period without another rent charge.
    public static LocalDate coverageEnd(Invoice invoice) {
        var issued = invoice.getBillingEndDate();
        var contract = invoice.getContract();
        if (issued == null || contract.getOriginalEndDate() == null || invoice.getStatus() == InvoiceStatus.CANCELLED
                || issued.isBefore(contract.getOriginalEndDate())) return issued;
        var last = boundary(YearMonth.from(startOf(invoice)).plusMonths(1), contract.getStartDate()).minusDays(1);
        if (last.isAfter(contract.getEndDate())) last = contract.getEndDate();
        return last.isAfter(issued) ? last : issued;
    }

    public void applyTo(Invoice invoice) {
        invoice.setBillingStartDate(start);
        invoice.setBillingEndDate(end);
        invoice.setDueDate(end.plusDays(5));
        invoice.setStatus(invoice.getDueDate().isBefore(LocalDate.now(PaymentTerms.ZONE))
                ? InvoiceStatus.OVERDUE : InvoiceStatus.UNPAID);
    }

    public static BillingPeriod of(Contract contract, Integer month, Integer year) {
        if (month == null || month < 1 || month > 12 || year == null || year < 2000 || year > 2100) {
            throw new CustomException("Kỳ hóa đơn phải có tháng từ 1 đến 12 và năm từ 2000 đến 2100.", 400);
        }
        var first = contract.getStartDate();
        var last = contract.getEndDate();
        if (first == null || last == null || !last.isAfter(first)) {
            throw new CustomException("Thời hạn hợp đồng không hợp lệ.", 400);
        }
        var period = YearMonth.of(year, month);
        var start = boundary(period, first);
        // As in the meter reminder, don't open another monthly charge on the expiry date.
        if (start.isBefore(first) || !start.isBefore(last)) {
            throw new CustomException("Kỳ hóa đơn nằm ngoài thời hạn hợp đồng.", 400);
        }
        var end = boundary(period.plusMonths(1), first).minusDays(1);
        return new BillingPeriod(start, end.isAfter(last) ? last : end);
    }
}
