package ra.demo.service.impl.landlord;

import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.ContractRequest;
import ra.demo.model.dto.response.ContractResponse;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.enums.ContractStatus;
import ra.demo.model.enums.RequestStatus;
import ra.demo.model.enums.RoomStatus;
import ra.demo.model.enums.UserRole;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;
import ra.demo.service.admin.SettlementService;
import ra.demo.service.common.ContractMapper;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.landlord.LandlordContractService;

@Service
@RequiredArgsConstructor
public class LandlordContractServiceImpl implements LandlordContractService {

    private final ContractRepository contractRepository;
    private final ra.demo.repository.LeaseEventRepository leaseEvents;
    private final RoomRepository roomRepository;
    private final UserRepository userRepository;
    private final RentalRequestRepository rentalRequestRepository;
    private final NotificationService notificationService;
    private final SettlementService settlement;
    private final IdentityService identities;
    private final ra.demo.service.common.CashbackService cashback;

    @Override
    @Transactional
    public ContractResponse createContract(Long landlordId, ContractRequest request) {
        Room room = roomRepository.findForMediaUpdate(request.getRoomId())
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy phòng trọ"));

        if (!room.getLandlord().getId().equals(landlordId)) {
            throw CustomException.forbidden("Bạn không có quyền tạo hợp đồng cho phòng này");
        }

        if (room.isSampleListing()) {
            throw CustomException.conflict("Không thể tạo hợp đồng cho phòng mẫu.");
        }
        PaymentTerms.requireBank(room.getLandlord());
        if (room.getLandlord().getEkycStatus() != ra.demo.model.enums.EkycStatus.VERIFIED) {
            throw CustomException.forbidden("Tài khoản của bạn (Chủ trọ) chưa được xác minh danh tính (eKYC). Vui lòng xác minh danh tính trước khi tạo hợp đồng.");
        }

        if (room.getStatus() != RoomStatus.DISPLAYING && room.getStatus() != RoomStatus.TEMPORARILY_HIDDEN) {
            throw CustomException.conflict("Phòng này không ở trạng thái trống để cho thuê");
        }

        if (!contractRepository.findByRoomIdAndStatus(room.getId(), ContractStatus.ACTIVE).isEmpty()
                || !contractRepository.findByRoomIdAndStatus(room.getId(), ContractStatus.PENDING_CONFIRM).isEmpty()) {
            throw CustomException.conflict("Phòng này hiện đã có hợp đồng đang hiệu lực hoặc đang chờ khách xác nhận");
        }

        if (request.getStartDate() == null || request.getEndDate() == null || !request.getEndDate().isAfter(request.getStartDate())) {
            throw CustomException.invalid("Ngày kết thúc hợp đồng phải sau ngày bắt đầu");
        }

        if (request.getMonthlyRent() == null || !Double.isFinite(request.getMonthlyRent()) || request.getMonthlyRent() <= 0) {
            throw CustomException.invalid("Giá thuê hàng tháng phải lớn hơn 0");
        }

        if (request.getDepositAmount() == null || !Double.isFinite(request.getDepositAmount()) || request.getDepositAmount() < 0) {
            throw CustomException.invalid("Tiền đặt cọc không được là số âm");
        }

        // Check if tenant exists
        String tenantStr = request.getTenantEmailOrPhone().trim();
        User tenant = userRepository.findByEmail(tenantStr)
                .orElseGet(() -> userRepository.findByPhoneNumber(tenantStr)
                        .orElseThrow(() -> CustomException.notFound("Không tìm thấy khách thuê với Email hoặc SĐT này. Khách thuê cần đăng ký tài khoản trước.")));

        if (tenant.getRole() != UserRole.TENANT) {
            throw CustomException.invalid("Tài khoản này không phải là khách thuê");
        }

        if (tenant.getFullName() == null || tenant.getPhoneNumber() == null) {
            throw CustomException.invalid("Thông tin cá nhân của khách thuê chưa đầy đủ và hợp lệ");
        }

        if (tenant.getEkycStatus() != ra.demo.model.enums.EkycStatus.VERIFIED) {
            throw CustomException.invalid("Tài khoản của khách thuê chưa được xác minh danh tính (eKYC). Vui lòng yêu cầu khách thuê xác minh trước khi ký hợp đồng.");
        }

        if (tenant.getIdCardNumber() == null || tenant.getIdCardNumber().isBlank()) {
            throw CustomException.invalid("Vui lòng đề nghị khách thuê bổ sung số CMND/CCCD trong hồ sơ trước khi lập hợp đồng.");
        }

        for (var booking : rentalRequestRepository.openForRoom(room)) {
            if (booking.getStatus() == RequestStatus.DEPOSIT_CONFIRMED) {
                if (!booking.getTenant().getId().equals(tenant.getId()) || booking.getLandlordCancelledAt() != null
                        || booking.getHoldStage() == ra.demo.model.enums.HoldStage.REVIEW)
                    throw CustomException.conflict("Phòng đang giữ cọc hoặc chờ đối soát.");
            } else if (booking.paymentOpen() || booking.getStatus() == RequestStatus.DEPOSIT_SUBMITTED
                    || (booking.getHoldStage() != null && booking.getTenant().getId().equals(tenant.getId())
                    && (booking.getStatus() == RequestStatus.PENDING || booking.getStatus() == RequestStatus.ACCEPTED))) {
                throw CustomException.conflict("Hãy hoàn tất bước giữ phòng trước khi lập hợp đồng.");
            }
        }

        identities.requireRecipient(room.getLandlord());
        Contract contract = Contract.builder()
                .room(room)
                .landlord(room.getLandlord())
                .tenant(tenant)
                .startDate(request.getStartDate())
                .endDate(request.getEndDate())
                .depositAmount(request.getDepositAmount())
                .monthlyRent(request.getMonthlyRent())
                .status(ContractStatus.PENDING_CONFIRM)
                .notes(request.getNotes())
                .landlordDob(request.getLandlordDob())
                .landlordHktt(request.getLandlordHktt())
                .landlordCmnd(request.getLandlordCmnd())
                .landlordCmndDate(request.getLandlordCmndDate())
                .landlordCmndPlace(request.getLandlordCmndPlace())
                .tenantDob(request.getTenantDob())
                .tenantHktt(request.getTenantHktt())
                .tenantCmnd(tenant.getIdCardNumber())
                .tenantCmndDate(tenant.getIdCardDate())
                .tenantCmndPlace(tenant.getIdCardPlace())
                .floorNumber(request.getFloorNumber())
                .roomNumber(request.getRoomNumber())
                .paymentMethod(request.getPaymentMethod())
                .electricityPrice(request.getElectricityPrice())
                .waterPrice(request.getWaterPrice())
                .build();

        ra.demo.service.common.ContractDocument.prepare(contract, request);
        cashback.prepareDraft(contract, request.isCommercialFeesEnabled());
        contract = contractRepository.save(contract);

        // Giữ phòng tạm ẩn trong lúc chờ khách thuê xem & ký xác nhận hợp đồng
        if (room.getStatus() == RoomStatus.DISPLAYING) {
            room.setStatus(RoomStatus.TEMPORARILY_HIDDEN);
            roomRepository.save(room);
        }

        notificationService.sendNotification(
                tenant,
                "Yêu cầu ký xác nhận hợp đồng thuê phòng",
                "Chủ trọ " + room.getLandlord().getFullName() + " đã gửi dự thảo hợp đồng phòng " + room.getRoomName() + ". Vui lòng kiểm tra điều khoản và bấm Xác nhận ký.",
                "/tenant/contracts"
        );

        return ContractMapper.forLandlord(contract);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ContractResponse> getLandlordContracts(Long landlordId, Pageable pageable) {
        return contractRepository.findByLandlordId(landlordId, pageable).map(ContractMapper::forLandlord);
    }

    @Override
    @Transactional
    public void terminateContract(Long landlordId, Long contractId) {
        Contract contract = settlement.prepareTermination(landlordId, contractId);
        boolean early = contract.getStartDate().isAfter(LocalDate.now(PaymentTerms.ZONE));
        if (contract.getPendingLeaseAction() != null)
            throw CustomException.conflict("Hãy xử lý đề xuất đang chờ trước khi hủy.");
        if (!early && (contract.getDepositCustodyStatus() != null && contract.getDepositCustodyStatus().isHeld()
                || leaseEvents.existsByContractId(contractId)
                || contract.getInvoices().stream().anyMatch(i -> i.getStatus() == ra.demo.model.enums.InvoiceStatus.PAID))) {
            throw CustomException.conflict("Vui lòng lập biên bản trả phòng để hai bên xác nhận.");
        }
        contract.setStatus(ContractStatus.TERMINATED);
        contractRepository.save(contract);

        Room room = roomRepository.findForMediaUpdate(contract.getRoom().getId()).orElseThrow();
        boolean hasOtherActiveContract = contractRepository.findByRoomIdAndStatus(room.getId(), ContractStatus.ACTIVE)
                .stream().anyMatch(c -> !c.getId().equals(contract.getId()));
        if (room.getStatus() == RoomStatus.RENTED && !hasOtherActiveContract) {
            room.setStatus(early || !rentalRequestRepository.findAllByRoomAndStatus(room,
                    RequestStatus.DEPOSIT_CONFIRMED).isEmpty()
                    ? RoomStatus.TEMPORARILY_HIDDEN : RoomStatus.DISPLAYING);
            roomRepository.save(room);
        }

        notificationService.sendNotification(
                contract.getTenant(),
                "Hợp đồng thuê phòng đã được thanh lý",
                early ? "Chủ trọ đã hủy trước ngày nhận phòng. Vui lòng theo dõi khoản hoàn tại mục hóa đơn và lịch xem phòng."
                        : "Chủ trọ đã thanh lý hợp đồng phòng " + room.getRoomName() + ". Vào Hợp đồng để xem chi tiết và kiểm tra quyền đánh giá.",
                "/tenant/contracts"
        );
    }

    @Override
    @Transactional
    public void deleteContract(Long landlordId, Long contractId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));

        if (!contract.getLandlord().getId().equals(landlordId)) {
            throw CustomException.forbidden("Bạn không có quyền thao tác trên hợp đồng này");
        }

        if (contract.getStatus() == ContractStatus.ACTIVE || contract.getStatus() == ContractStatus.EXPIRED) {
            throw CustomException.conflict("Không thể xóa hợp đồng đang hiệu lực. Vui lòng hủy hợp đồng trước.");
        }

        if ((contract.getInvoices() != null && !contract.getInvoices().isEmpty()) || contract.getReview() != null) {
            throw CustomException.conflict("Không thể xóa hợp đồng đã phát sinh hóa đơn hoặc đánh giá nhằm bảo toàn lịch sử giao dịch.");
        }

        if (leaseEvents.existsByContractId(contractId))
            throw CustomException.conflict("Hợp đồng đã có lịch sử bàn giao hoặc gia hạn.");
        contractRepository.delete(contract);
    }
}
