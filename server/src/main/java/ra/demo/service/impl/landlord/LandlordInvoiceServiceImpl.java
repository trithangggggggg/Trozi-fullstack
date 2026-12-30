package ra.demo.service.impl.landlord;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.InvoiceRequest;
import ra.demo.model.dto.response.InvoiceContractOption;
import ra.demo.model.dto.response.InvoiceResponse;
import ra.demo.model.dto.response.LandlordRevenue;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Invoice;
import ra.demo.model.entity.MeterReadings;
import ra.demo.model.entity.User;
import ra.demo.model.enums.ContractStatus;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.repository.ChatMessageRepository;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.InvoiceRepository;
import ra.demo.service.common.BillingPeriod;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.InvoiceMapper;
import ra.demo.service.common.MeterTimeline;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.landlord.LandlordInvoiceService;

@Service
@RequiredArgsConstructor
public class LandlordInvoiceServiceImpl implements LandlordInvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final MeterTimeline meters;
    private final ChatMessageRepository chatMessages;
    private final ContractRepository contractRepository;
    private final NotificationService notificationService;
    private final InvoiceMapper mapper;
    private final IdentityService identities;

    @Override
    @Transactional(readOnly = true)
    public List<InvoiceContractOption> invoiceOptions(Long landlordId) {
        return contractRepository.invoiceOptions(landlordId);
    }

    @Override
    @Transactional(readOnly = true)
    public InvoiceResponse previewInvoice(Long landlordId, InvoiceRequest request) {
        return mapper.map(prepare(landlordId, request, false));
    }

    private Invoice prepare(Long landlordId, InvoiceRequest request, boolean lock) {
        Contract contract = (lock ? contractRepository.findLockedById(request.getContractId())
                : contractRepository.findById(request.getContractId()))
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));

        if (!contract.getLandlord().getId().equals(landlordId)) {
            throw CustomException.forbidden("Bạn không có quyền thao tác trên hợp đồng này");
        }

        PaymentTerms.requireBank(contract.getLandlord());
        identities.requireRecipient(contract.getLandlord());
        boolean finalPeriod = contract.getStatus() == ContractStatus.EXPIRED && contract.getReturnedOn() == null
                && contract.getRoom().getStatus() == ra.demo.model.enums.RoomStatus.RENTED
                && !contractRepository.existsByRoomIdAndIdGreaterThanAndStatusIn(contract.getRoom().getId(),
                        contract.getId(), java.util.List.of(ContractStatus.ACTIVE, ContractStatus.EXPIRED));
        if (contract.getStatus() != ContractStatus.ACTIVE && !finalPeriod) {
            throw CustomException.conflict("Chỉ có thể tạo hóa đơn trong thời hạn thuê và trước khi trả phòng");
        }

        BillingPeriod period = checkedPeriod(contract, request, null);
        Invoice invoice = Invoice.builder().contract(contract).build();
        period.applyTo(invoice);
        InvoiceCharges.apply(invoice, request);

        return invoice;
    }

    @Override
    @Transactional
    public InvoiceResponse generateInvoice(Long landlordId, InvoiceRequest request) {
        Invoice invoice = invoiceRepository.save(prepare(landlordId, request, true));
        Contract contract = invoice.getContract();
        NumberFormat currencyFormat = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN"));
        String formattedAmount = currencyFormat.format(invoice.getTotalAmount());

        notificationService.sendNotification(
                contract.getTenant(),
                "Hóa đơn tháng " + request.getMonth() + "/" + request.getYear(),
                "Chủ trọ " + contract.getLandlord().getFullName() + " đã tạo hóa đơn mới cho phòng " + contract.getRoom().getRoomName() + ". Tổng tiền: " + formattedAmount + ". Hạn nộp: " + invoice.getDueDate() + ". Vui lòng kiểm tra và thanh toán.",
                "/tenant/invoices"
        );

        return mapper.map(invoice);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<InvoiceResponse> getLandlordInvoices(Long landlordId, Integer month, Integer year, InvoiceStatus status, String search, Pageable pageable) {
        var result = mapper.mapPage(invoiceRepository.findByFilters(landlordId, month, year, status, search.strip(), pageable));
        if (result.hasContent()) {
            var sent = chatMessages.sentInvoiceIds(result.stream().map(InvoiceResponse::getId).toList());
            result.forEach(i -> i.setSentToChat(sent.contains(i.getId())));
        }
        return result;
    }

    @Override
    @Transactional
    public InvoiceResponse updateInvoice(Long landlordId, Long invoiceId, InvoiceRequest request) {
        Invoice invoice = lockedDirectInvoice(landlordId, invoiceId);
        requireEditable(invoice);
        Contract contract = invoice.getContract();
        if (!contract.getId().equals(request.getContractId())) {
            throw CustomException.invalid("Không thể đổi hợp đồng của hóa đơn.");
        }
        PaymentTerms.requireVersion(invoice, request.getVersion());
        if (invoice.getReadings() != null && (request.getReadings() == null ||
                !invoice.getMonth().equals(request.getMonth()) || !invoice.getYear().equals(request.getYear()))) {
            throw CustomException.conflict("Giữ nguyên kỳ và nhập đủ chỉ số khi sửa hóa đơn đã chốt công tơ.");
        }
        BillingPeriod period = checkedPeriod(contract, request, invoice);
        period.applyTo(invoice);
        InvoiceCharges.apply(invoice, request);
        return mapper.map(invoiceRepository.saveAndFlush(invoice));
    }

    private BillingPeriod checkedPeriod(Contract contract, InvoiceRequest request, Invoice current) {
        var period = BillingPeriod.of(contract, request.getMonth(), request.getYear());
        boolean changed = current == null || !request.getMonth().equals(current.getMonth())
                || !request.getYear().equals(current.getYear());
        if (changed && invoiceRepository.existsByContractIdAndMonthAndYear(
                contract.getId(), request.getMonth(), request.getYear())) {
            throw CustomException.conflict("Hóa đơn tháng " + request.getMonth() + "/" + request.getYear()
                    + " của hợp đồng này đã tồn tại.");
        }
        if (request.getReadings() != null) meters.check(contract, period.start(), request.getReadings());
        return period;
    }

    private MeterReadings adjacent(Contract contract, YearMonth month) {
        return invoiceRepository.findByContractIdAndMonthAndYear(
                contract.getId(), month.getMonthValue(), month.getYear())
                .filter(i -> i.getStatus() != InvoiceStatus.CANCELLED)
                .map(Invoice::getReadings).orElse(null);
    }

    private Invoice lockedDirectInvoice(Long landlordId, Long invoiceId) {
        // Match the contract -> direct invoice lock order used by renewal.
        var contractId = invoiceRepository.contractIdForInvoice(invoiceId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hóa đơn"));
        var contract = contractRepository.findLockedById(contractId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));
        var invoice = invoiceRepository.findLockedById(invoiceId)
                .filter(i -> i.getContract().getId().equals(contractId))
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hóa đơn"));
        if (!contract.getLandlord().getId().equals(landlordId)) {
            throw CustomException.forbidden("Bạn không có quyền thao tác trên hóa đơn này");
        }
        if ("PLATFORM".equals(invoice.getPaymentRecipient())) {
            throw CustomException.forbidden("Hóa đơn kỳ đầu do Sàn quản lý và xác nhận thanh toán.");
        }
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw CustomException.conflict("Hóa đơn đã hủy.");
        }
        return invoice;
    }

    private boolean editableStatus(Invoice invoice) {
        return invoice.getStatus() == InvoiceStatus.UNPAID || invoice.getStatus() == InvoiceStatus.OVERDUE;
    }

    private void requireEditable(Invoice invoice) {
        if (invoice.getContract().getReturnedOn() != null) {
            throw CustomException.conflict("Hai bên đã xác nhận trả phòng, không thể sửa hoặc xóa hóa đơn.");
        }
        if (!editableStatus(invoice)) {
            throw CustomException.conflict("Không thể sửa hoặc xóa hóa đơn đã thanh toán hoặc đang chờ xác nhận.");
        }
    }

    @Override
    @Transactional
    public void deleteInvoice(Long landlordId, Long invoiceId, Long version) {
        Invoice invoice = lockedDirectInvoice(landlordId, invoiceId);
        PaymentTerms.requireVersion(invoice, version);
        requireEditable(invoice);
        if (invoice.getReadings() != null) {
            var contract = invoice.getContract();
            if (adjacent(contract, YearMonth.of(invoice.getYear(), invoice.getMonth()).plusMonths(1)) != null) {
                throw CustomException.conflict("Không thể xóa vì chỉ số đã được dùng cho kỳ tiếp theo.");
            }
        }
        invoiceRepository.delete(invoice);
    }

    @Override
    @Transactional
    public void markAsPaid(Long landlordId, Long invoiceId) {
        Invoice invoice = lockedDirectInvoice(landlordId, invoiceId);
        if (invoice.getStatus() != InvoiceStatus.PENDING_CONFIRM) {
            throw CustomException.conflict("Chỉ xác nhận nhận tiền khi hóa đơn đang chờ đối soát.");
        }

        invoice.setStatus(InvoiceStatus.PAID);
        invoice.setPaidAt(LocalDateTime.now(PaymentTerms.ZONE));
        invoiceRepository.save(invoice);

        User tenant = invoice.getContract().getTenant();
        String roomName = invoice.getContract().getRoom().getRoomName();

        notificationService.sendNotification(
                tenant,
                "Chủ trọ xác nhận đã nhận tiền",
                "Chủ trọ đã xác nhận thanh toán hóa đơn phòng " + roomName + " (Tháng " + invoice.getMonth() + "/" + invoice.getYear() + "). Cảm ơn bạn!",
                "/tenant/invoices"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public LandlordRevenue getRevenueStats(Long landlordId, Integer year) {
        int target = year == null ? LocalDate.now(PaymentTerms.ZONE).getYear() : year;
        return RevenueReport.from(target, invoiceRepository.revenueByMonth(landlordId, target));
    }
}
