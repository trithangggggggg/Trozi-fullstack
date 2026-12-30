package ra.demo.service.impl.tenant;

import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.RentalRequestDto;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.model.entity.BookingEvent.Actor;
import ra.demo.model.entity.BookingEvent.Kind;
import ra.demo.model.entity.RentalRequest;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.enums.RequestStatus;
import ra.demo.model.enums.RoomStatus;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;
import ra.demo.service.common.BookingGuard;
import ra.demo.service.common.BookingHistory;
import ra.demo.service.common.CommonRentalRequestService;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.tenant.TenantRentalRequestService;

@Service
@RequiredArgsConstructor
public class TenantRentalRequestServiceImpl implements TenantRentalRequestService {
    @Value("${admin.viewing-deposit:50000}") private Double adminViewingDeposit;

    private final RentalRequestRepository rentalRequestRepository;
    private final InvoiceRepository invoices;
    private final UserRepository userRepository;
    private final BookingHistory history;
    private final BookingGuard guard;
    private final RoomRepository roomRepository;
    private final NotificationService notificationService;
    private final CommonRentalRequestService commonRentalRequestService;

    @Override
    @Transactional
    public RentalRequest createRequest(String email, Long roomId, RentalRequestDto dto) {
        User tenant = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        if (invoices.existsByContractTenantIdAndFalseClaimRestrictionThroughGreaterThanEqual(
                tenant.getId(), LocalDate.now(PaymentTerms.ZONE))) {
            throw CustomException.forbidden(
                    "Quyền đặt lịch mới đang tạm dừng theo kết quả xác minh khiếu nại. Vui lòng xem thông báo từ Sàn.");
        }

        Room room = roomRepository.findForMediaUpdate(roomId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin phòng trọ"));

        if (room.isSampleListing()) {
            throw CustomException.conflict("Phòng mẫu không nhận lịch xem hoặc giữ phòng.");
        }
        if (room.getLandlord().getId().equals(tenant.getId())) {
            throw CustomException.forbidden("Bạn không thể gửi yêu cầu thuê phòng của chính mình");
        }

        if (Boolean.TRUE.equals(room.getHiddenByAdmin())
                || room.getLandlord().getStatus() != UserStatus.ACTIVE) {
            throw CustomException.conflict("Tin phòng không còn công khai. Vui lòng chọn phòng khác.");
        }
        if (room.getStatus() != RoomStatus.DISPLAYING) {
            throw CustomException.conflict("Phòng trọ này hiện tại không khả dụng để thuê");
        }

        var active = List.of(RequestStatus.PENDING, RequestStatus.ACCEPTED, RequestStatus.DEPOSIT_SUBMITTED);
        if (rentalRequestRepository.countByTenantAndHoldStageIsNotNullAndStatusIn(tenant, active) >= 5)
            throw CustomException.conflict("Bạn có 5 lịch đang mở. Hãy kết thúc lịch không còn nhu cầu trước khi đặt thêm.");
        if (!rentalRequestRepository.heldRoomIds(List.of(room.getId()), java.time.Instant.now()).isEmpty())
            throw CustomException.conflict("Phòng đang có lượt giữ. Bạn có thể vào danh sách chờ.");
        if (rentalRequestRepository.existsByTenantIdAndRoomIdAndStatusIn(tenant.getId(), room.getId(), active)) {
            throw CustomException.conflict("Bạn đang có một yêu cầu thuê chờ xử lý cho phòng trọ này rồi.");
        }

        RentalRequest request = RentalRequest.builder()
                .tenant(tenant)
                .room(room)
                .message(dto.getMessage())
                .preferredViewingTime(dto.isDirectHold() ? null : dto.getPreferredViewingTime())
                .viewingAt(dto.isDirectHold() ? null : ra.demo.service.common.ViewingHoldService.futureTime(dto.getPreferredViewingTime()))
                .holdStage(dto.isDirectHold() ? ra.demo.model.enums.HoldStage.INTERESTED : ra.demo.model.enums.HoldStage.VIEWING)
                .stageDeadline(java.time.Instant.now().plus(java.time.Duration.ofDays(1)))
                .status(RequestStatus.PENDING)
                .build();

        RentalRequest saved = rentalRequestRepository.save(request);
        history.add(saved, dto.isDirectHold() ? Kind.HOLD_REQUESTED : Kind.VIEWING_REQUESTED, Actor.TENANT);

        notificationService.sendNotification(
                room.getLandlord(),
                dto.isDirectHold() ? "Yêu cầu giữ phòng trực tiếp" : "Lịch xem phòng mới",
                "Người thuê " + tenant.getFullName() + (dto.isDirectHold() ? " muốn giữ ngay phòng " : " đã gửi lịch xem miễn phí cho phòng ") + room.getRoomName(),
                "/landlord/requests"
        );

        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RentalRequestResponse> getMyRequests(String email, Pageable pageable) {
        User tenant = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));
        return rentalRequestRepository.findAllByTenant(tenant, pageable)
                .map(commonRentalRequestService::mapToResponse);
    }

    @Override
    @Transactional
    public RentalRequest cancelRequest(String email, Long id, String reason) {
        User tenant = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        RentalRequest request = rentalRequestRepository.findLockedById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy yêu cầu thuê phòng"));

        if (!request.getTenant().getId().equals(tenant.getId())) {
            throw CustomException.forbidden("Bạn không có quyền hủy yêu cầu này");
        }

        if (request.getStatus() != RequestStatus.PENDING) {
            throw CustomException.conflict("Chỉ có thể hủy yêu cầu đang chờ xử lý");
        }

        request.setRejectReason(BookingHistory.reason(request, reason, "Người thuê đã rút yêu cầu."));
        request.setStageDeadline(null);
        request.setStatus(RequestStatus.CANCELLED);
        history.add(request, Kind.CANCELLED, Actor.TENANT);
        notificationService.sendNotification(request.getRoom().getLandlord(), "Khách đã hủy lịch LH" + id,
                request.getRejectReason(), "/landlord/requests");
        return rentalRequestRepository.save(request);
    }

    @Override
    @Transactional
    public void deleteRequest(String email, Long id) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        RentalRequest request = rentalRequestRepository.findLockedById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy yêu cầu thuê phòng"));

        if (!request.getTenant().getId().equals(user.getId()) &&
            !request.getRoom().getLandlord().getId().equals(user.getId()) &&
            user.getRole() != UserRole.ADMIN) {
            throw CustomException.forbidden("Bạn không có quyền xóa lịch hẹn này");
        }

        if (request.getStatus() != RequestStatus.CANCELLED && request.getStatus() != RequestStatus.REJECTED) {
            throw CustomException.conflict("Chỉ có thể xóa lịch hẹn đã hủy hoặc đã bị từ chối. Không thể xóa giao dịch đang hoạt động hoặc đã phát sinh đặt cọc.");
        }

        if (user.getRole() == UserRole.ADMIN) {
            if (request.getPostViewingFeedback() != null || request.getDepositAmount() != null)
                throw CustomException.conflict("Cần lưu lịch sử để đối soát giao dịch và phản hồi.");
            rentalRequestRepository.delete(request);
        }
        else if (user.getId().equals(request.getTenant().getId())) request.setTenantArchived(true);
        else request.setOwnerArchived(true);
    }

    @Override
    @Transactional
    public RentalRequestResponse tenantConfirmDeposit(String email, Long id) {
        User tenant = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        RentalRequest request = guard.lock(id);

        if (!request.getTenant().getId().equals(tenant.getId())) {
            throw CustomException.forbidden("Bạn không có quyền thao tác trên yêu cầu này");
        }

        if (request.getStatus() != RequestStatus.ACCEPTED) {
            throw CustomException.conflict("Chỉ có thể đặt cọc cho yêu cầu đã được chấp nhận");
        }

        if (request.getRoom().getStatus() != RoomStatus.DISPLAYING) {
            throw CustomException.conflict("Phòng này hiện đã được đặt cọc hoặc không còn trống để giao dịch.");
        }

        if (request.getHoldStage() != null && !request.paymentOpen())
            throw CustomException.conflict("Chỉ chuyển tiền khi chủ trọ đã duyệt giữ phòng và mã còn hạn.");
        guard.requireAvailable(request);

        if (request.getHoldStage() == null) request.setDepositAmount(adminViewingDeposit);
        else {
            request.setHoldStage(ra.demo.model.enums.HoldStage.VERIFYING);
            request.setStageDeadline(null);
        }
        request.setStatus(RequestStatus.DEPOSIT_SUBMITTED);
        history.add(request, Kind.TRANSFER_REPORTED, Actor.TENANT);
        RentalRequest saved = rentalRequestRepository.save(request);

        List<User> admins = userRepository.findByRole(UserRole.ADMIN);
        for (User admin : admins) {
            notificationService.sendNotification(
                    admin,
                    "Yêu cầu duyệt cọc giữ phòng",
                    "Khách thuê " + tenant.getFullName() +
                    " báo đã chuyển khoản cọc giữ phòng cho: " + request.getRoom().getRoomName() + ".",
                    "/admin/rental-requests"
            );
        }

        return commonRentalRequestService.mapToResponse(saved);
    }
}
