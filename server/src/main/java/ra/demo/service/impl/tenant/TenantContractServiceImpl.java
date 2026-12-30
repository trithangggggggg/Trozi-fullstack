package ra.demo.service.impl.tenant;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.response.ContractResponse;
import ra.demo.model.entity.BookingEvent.Actor;
import ra.demo.model.entity.BookingEvent.Kind;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Invoice;
import ra.demo.model.entity.RentalRequest;
import ra.demo.model.entity.Room;
import ra.demo.model.enums.ContractStatus;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.model.enums.RequestStatus;
import ra.demo.model.enums.RoomStatus;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.service.common.BookingHistory;
import ra.demo.service.common.ContractMapper;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.tenant.TenantContractService;

@Service
@RequiredArgsConstructor
public class TenantContractServiceImpl implements TenantContractService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final BookingHistory history;
    private final ContractRepository contractRepository;
    private final RoomRepository roomRepository;
    private final InvoiceRepository invoiceRepository;
    private final RentalRequestRepository rentalRequestRepository;
    private final NotificationService notificationService;
    private final IdentityService identities;
    private final ra.demo.service.common.CashbackService cashback;

    @Value("${admin.viewing-deposit:50000}")
    private Double adminViewingDeposit;

    @Override
    @Transactional(readOnly = true)
    public Page<ContractResponse> getTenantContracts(Long tenantId, Pageable pageable) {
        var eligible = new java.util.HashSet<>(contractRepository.reviewableIds(tenantId,null,LocalDate.now(VN_ZONE)));
        return contractRepository.findByTenantId(tenantId, pageable).map(contract -> {
            var dto = ContractMapper.forTenantOrAdmin(contract);
            dto.setReviewEligible(eligible.contains(contract.getId()));
            return dto;
        });
    }

    @Override
    @Transactional
    public ContractResponse confirmContract(Long tenantId, Long contractId) {
        return confirmContract(tenantId, contractId, null);
    }

    @Override
    @Transactional
    public ContractResponse confirmContract(Long tenantId, Long contractId, String ink) {
        Contract contract = contractRepository.findLockedById(contractId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));

        if (!contract.getTenant().getId().equals(tenantId)) {
            throw CustomException.forbidden("Bạn không có quyền xác nhận hợp đồng này");
        }

        if (contract.getStatus() != ContractStatus.PENDING_CONFIRM) {
            throw CustomException.conflict("Hợp đồng này không ở trạng thái chờ xác nhận");
        }

        Room room = roomRepository.findForMediaUpdate(contract.getRoom().getId()).orElseThrow();
        if (!contractRepository.findByRoomIdAndStatus(room.getId(), ContractStatus.ACTIVE).isEmpty()) {
            throw CustomException.conflict("Phòng này hiện đã có hợp đồng khác đang hiệu lực");
        }

        ra.demo.service.common.ContractDocument.sign(contract, ink);
        identities.requireRecipient(contract.getLandlord());
        contract.setStatus(ContractStatus.ACTIVE);
        contract = contractRepository.save(contract);

        room.setStatus(RoomStatus.RENTED);
        roomRepository.save(room);

        LocalDate startDate = contract.getStartDate();
        List<RentalRequest> roomRequests = rentalRequestRepository.lockOpenForRoom(room);
        if (roomRequests.stream().anyMatch(req -> req.getStatus() == RequestStatus.DEPOSIT_CONFIRMED
                && req.getLandlordCancelledAt() != null))
            throw CustomException.conflict("Vui lòng chờ Sàn hoàn cọc cho lịch đã bị hủy trước khi ký.");
        if (roomRequests.stream().anyMatch(req -> req.paymentOpen() || req.getStatus() == RequestStatus.DEPOSIT_SUBMITTED
                || (req.getStatus() == RequestStatus.DEPOSIT_CONFIRMED && !req.getTenant().getId().equals(tenantId))))
            throw CustomException.conflict("Phòng đang có lượt giữ hoặc cọc khác cần đối soát.");
        RentalRequest credit = roomRequests.stream().filter(req ->
                req.getTenant().getId().equals(tenantId) && req.getStatus() == RequestStatus.DEPOSIT_CONFIRMED)
                .filter(req -> !invoiceRepository.existsByViewingRequestId(req.getId()))
                .findFirst().orElse(null);

        if (credit != null && credit.getHoldStage() != null) {
            if (credit.getHoldStage() != ra.demo.model.enums.HoldStage.SIGNING ||
                    credit.getStageDeadline() == null || !java.time.Instant.now().isBefore(credit.getStageDeadline()))
                throw CustomException.conflict("Khoản cọc đang chờ đối soát. Vui lòng liên hệ Sàn.");
            credit.setHoldStage(ra.demo.model.enums.HoldStage.CREDITED);
            credit.setStageDeadline(null);
        }

        var firstPeriod = ra.demo.service.common.BillingPeriod.of(contract, startDate.getMonthValue(), startDate.getYear());
        Invoice invoice = Invoice.builder()
                .contract(contract)
                .month(startDate.getMonthValue())
                .year(startDate.getYear())
                .electricityIndex(0.0)
                .waterIndex(0.0)
                .electricityFee(0.0)
                .waterFee(0.0)
                .internetFee(0.0)
                .serviceFee(0.0)
                .status(InvoiceStatus.UNPAID)
                .dueDate(LocalDate.now(VN_ZONE).plusDays(3))
                .billingStartDate(startDate)
                .billingEndDate(firstPeriod.end())
                .build();
        PaymentTerms.firstInvoice(invoice, credit, adminViewingDeposit);
        if (credit != null) history.add(credit, Kind.CREDIT_APPLIED, Actor.TENANT);
        cashback.apply(invoice);
        contract.clearDraftSignals();
        invoiceRepository.save(invoice);

        // Từ chối các yêu cầu còn mở của khách thuê khác cho phòng này
        for (RentalRequest req : roomRequests) {
            boolean isOpen = req.getStatus() == RequestStatus.PENDING
                    || req.getStatus() == RequestStatus.ACCEPTED;
            if (isOpen && !req.getTenant().getId().equals(tenantId)) {
                req.setStatus(RequestStatus.REJECTED);
                req.setStageDeadline(null);
                req.setRejectReason("Phòng trọ này đã được cho thuê");
                history.add(req, Kind.ROOM_TAKEN, Actor.SYSTEM);
                rentalRequestRepository.save(req);
                notificationService.sendNotification(
                        req.getTenant(),
                        "Yêu cầu thuê phòng đã kết thúc",
                        "Phòng " + room.getRoomName() + " đã được ký hợp đồng thuê.",
                        "/tenant/requests"
                );
            }
        }

        NumberFormat currencyFormat = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN"));
        String formattedAmount = currencyFormat.format(invoice.getTotalAmount());

        notificationService.sendNotification(
                contract.getLandlord(),
                "Khách thuê đã ký xác nhận hợp đồng",
                "Khách thuê " + contract.getTenant().getFullName() + " đã xác nhận ký hợp đồng phòng " + room.getRoomName() + ". Hợp đồng đã có hiệu lực và hóa đơn kỳ đầu (" + formattedAmount + ") đã được tạo.",
                "/landlord/contracts"
        );
        notificationService.sendNotification(
                contract.getTenant(),
                "Hợp đồng có hiệu lực & Hóa đơn kỳ đầu",
                "Bạn đã ký xác nhận hợp đồng phòng " + room.getRoomName() + ". Hóa đơn kỳ đầu là " + formattedAmount
                        + (invoice.getTenantCashbackAmount() > 0 ? ", đã trừ quà dọn phòng Trozi "
                        + currencyFormat.format(invoice.getTenantCashbackAmount()) : "")
                        + ". Vui lòng thanh toán qua Sàn Trozi."
                        + (startDate.isAfter(LocalDate.now(VN_ZONE).plusDays(14))
                        ? " Để được bảo vệ, nên thanh toán trong vòng 14 ngày trước khi nhận phòng." : ""),
                "/tenant/invoices"
        );

        return ContractMapper.forTenantOrAdmin(contract);
    }

    @Override
    @Transactional
    public ContractResponse rejectContract(Long tenantId, Long contractId, String reason) {
        Contract contract = contractRepository.findLockedById(contractId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));

        if (!contract.getTenant().getId().equals(tenantId)) {
            throw CustomException.forbidden("Bạn không có quyền từ chối hợp đồng này");
        }

        if (contract.getStatus() != ContractStatus.PENDING_CONFIRM) {
            throw CustomException.conflict("Chỉ có thể từ chối hợp đồng đang chờ xác nhận");
        }

        String rejectNote = (reason != null && !reason.isBlank()) ? reason.trim() : "Khách thuê từ chối ký hợp đồng";
        contract.setStatus(ContractStatus.TERMINATED);
        contract.clearDraftSignals();
        contract.setNotes((contract.getNotes() != null && !contract.getNotes().isBlank() ? contract.getNotes() + "\n" : "")
                + "[Khách thuê từ chối]: " + rejectNote);
        contract = contractRepository.save(contract);

        Room room = contract.getRoom();
        boolean hasConfirmedDeposit = rentalRequestRepository.existsByRoomAndStatus(room, RequestStatus.DEPOSIT_CONFIRMED);
        if (room.getStatus() == RoomStatus.TEMPORARILY_HIDDEN && !Boolean.TRUE.equals(room.getHiddenByAdmin()) && !hasConfirmedDeposit) {
            room.setStatus(RoomStatus.DISPLAYING);
            roomRepository.save(room);
        }

        notificationService.sendNotification(
                contract.getLandlord(),
                "Khách thuê từ chối dự thảo hợp đồng",
                "Khách thuê " + contract.getTenant().getFullName() + " đã từ chối dự thảo hợp đồng phòng " + room.getRoomName() + ". Lý do: " + rejectNote,
                "/landlord/contracts"
        );

        return ContractMapper.forTenantOrAdmin(contract);
    }
}
