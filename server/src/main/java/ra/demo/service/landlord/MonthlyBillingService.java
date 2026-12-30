package ra.demo.service.landlord;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.InvoiceRequest;
import ra.demo.model.dto.response.*;
import ra.demo.model.entity.Invoice;
import ra.demo.model.entity.MeterReadings;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.repository.InvoiceRepository;
import ra.demo.service.common.BillingPeriod;
import ra.demo.service.common.MeterTimeline;
import ra.demo.service.common.PaymentTerms;

@Service
@RequiredArgsConstructor
public class MonthlyBillingService {
    private final InvoiceRepository invoices;
    private final LandlordInvoiceService billing;
    private final MeterTimeline meters;

    public record Row(InvoiceContractOption contract, Long invoiceId, MeterReadings current,
                      MeterReadings previous, MeterReadings next, Double previousElectricity, Double previousWater,
                      MeterTimeline.Handover handover, boolean startsAtHandover) {}

    @Transactional(readOnly = true)
    public List<Row> worksheet(Long owner, int month, int year) {
        if (month < 1 || month > 12 || year < 2000 || year > 2100)
            throw new CustomException("Kỳ hóa đơn không hợp lệ.", 400);
        var period = YearMonth.of(year, month);
        int key = year * 12 + month;
        Map<Long, Invoice> previous = new HashMap<>(), current = new HashMap<>(), next = new HashMap<>();
        for (var bill : invoices.billingWindow(owner, key - 1, key + 1)) {
            int offset = bill.getYear() * 12 + bill.getMonth() - key;
            if (offset != 0 && bill.getStatus() == InvoiceStatus.CANCELLED) continue;
            (offset == 0 ? current : offset < 0 ? previous : next).put(bill.getContract().getId(), bill);
        }
        List<Row> result = new ArrayList<>();
        var options = billing.invoiceOptions(owner);
        var handovers = meters.handovers(options.stream().map(InvoiceContractOption::id).toList());
        for (var c : options) {
            var start = BillingPeriod.boundary(period, c.startDate());
            if (start.isBefore(c.startDate()) || !start.isBefore(c.endDate())) continue;
            var now = current.get(c.id());
            var prev = previous.get(c.id());
            var after = next.get(c.id());
            var handover = handovers.get(c.id());
            result.add(new Row(c, now == null ? null : now.getId(), now == null ? null : now.getReadings(),
                    prev == null ? null : prev.getReadings(), after == null ? null : after.getReadings(),
                    prev == null ? null : prev.getElectricityIndex(), prev == null ? null : prev.getWaterIndex(),
                    handover, handover != null && handover.date().equals(start)));
        }
        return result;
    }

    public record Quote(Long contractId, String tenantName, String roomName, LocalDate start, LocalDate end,
                        LocalDate dueDate, MeterReadings readings, Double electricity, Double water,
                        Double rent, Double electricityFee, Double waterFee, Double internetFee, Double serviceFee,
                        Double additionalFee, Double total) {
        static Quote from(InvoiceResponse i) {
            return new Quote(i.getContractId(), i.getTenantName(), i.getRoomName(),
                    i.getBillingStartDate(), i.getBillingEndDate(), i.getDueDate(), i.getReadings(),
                    i.getElectricityIndex(), i.getWaterIndex(), i.getRoomFee(), i.getElectricityFee(), i.getWaterFee(),
                    i.getInternetFee(), i.getServiceFee(), i.getAdditionalFee(), i.getTotalAmount());
        }
    }

    public record Batch(@NotNull @Size(min=1, max=50) List<@NotNull @Valid InvoiceRequest> items,
                        @Size(max=50) List<@NotNull Quote> reviewed) {
        List<InvoiceRequest> ordered() {
            if (items == null || items.isEmpty() || items.size() > 50)
                throw new CustomException("Chọn từ 1 đến 50 hợp đồng.", 400);
            var first = items.getFirst();
            var ids = new HashSet<Long>();
            for (var item : items) {
                if (!ids.add(item.getContractId()) || !first.getYear().equals(item.getYear())
                        || !first.getMonth().equals(item.getMonth()))
                    throw new CustomException("Mỗi hợp đồng chỉ được chọn một lần trong cùng kỳ.", 400);
                if (item.getReadings() == null || item.getDepositFee() != null && item.getDepositFee() != 0)
                    throw new CustomException("Chốt hàng loạt cần đủ chỉ số và không thu thêm tiền cọc.", 400);
            }
            // Acquire contract locks in the same order for overlapping batches.
            return items.stream().sorted(Comparator.comparing(InvoiceRequest::getContractId)).toList();
        }
    }

    @Transactional(readOnly = true)
    public List<Quote> preview(Long owner, Batch batch) {
        return batch.ordered().stream().map(item -> Quote.from(process(owner, item, false))).toList();
    }

    @Transactional
    public List<Long> issue(Long owner, Batch batch) {
        var items = batch.ordered();
        if (batch.reviewed() == null || batch.reviewed().size() != items.size())
            throw new CustomException("Hãy xem trước tất cả hóa đơn trước khi chốt.", 400);
        List<Long> ids = new ArrayList<>();
        for (var item : items) {
            var invoice = process(owner, item, true);
            // Recompute under lock. A mismatch rolls back all invoices and their notifications.
            if (!Quote.from(invoice).equals(batch.reviewed().get(ids.size()))) {
                throw new CustomException("Chi phí hoặc chỉ số đã thay đổi. Hãy xem trước lại toàn bộ kỳ.", 409);
            }
            ids.add(invoice.getId());
        }
        return ids;
    }

    private InvoiceResponse process(Long owner, InvoiceRequest item, boolean issue) {
        try {
            return issue ? billing.generateInvoice(owner, item) : billing.previewInvoice(owner, item);
        } catch (CustomException e) {
            throw new CustomException("Hợp đồng #" + item.getContractId() + " · " + e.getMessage(), e.getStatus());
        }
    }

    public record Ledger(LocalDate today, List<Receivable> items) {}

    @Transactional(readOnly = true)
    public Ledger ledger(Long owner) {
        return new Ledger(LocalDate.now(PaymentTerms.ZONE), invoices.openReceivables(owner));
    }
}
