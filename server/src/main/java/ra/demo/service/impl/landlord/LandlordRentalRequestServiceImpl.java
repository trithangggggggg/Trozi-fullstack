package ra.demo.service.impl.landlord;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.model.entity.BookingEvent.Actor;
import ra.demo.model.entity.BookingEvent.Kind;
import ra.demo.model.entity.RentalRequest;
import ra.demo.model.entity.User;
import ra.demo.model.enums.ReputationEvent;
import ra.demo.model.enums.RequestStatus;
import ra.demo.model.enums.UserRole;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.repository.UserRepository;
import ra.demo.service.common.BookingGuard;
import ra.demo.service.common.BookingHistory;
import ra.demo.service.common.CommonRentalRequestService;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.landlord.LandlordRentalRequestService;

@Service
@RequiredArgsConstructor
public class LandlordRentalRequestServiceImpl implements LandlordRentalRequestService {

    private final RentalRequestRepository rentalRequestRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final CommonRentalRequestService commonRentalRequestService;
    private final BookingHistory history;
    private final BookingGuard guard;
    private final InvoiceRepository invoices;
    private final ra.demo.service.common.OwnerActivityService activity;
    private final ra.demo.service.common.ReputationService reputation;

    @Override
    @Transactional
    public void cancelPaidViewing(String email, Long id, String reason) {
        RentalRequest request = rentalRequestRepository.findLockedById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy lịch hẹn."));
        User owner = request.getRoom().getLandlord();
        if (!owner.getEmail().equals(email) || owner.getRole() != UserRole.LANDLORD)
            throw CustomException.forbidden("Bạn không sở hữu lịch hẹn này.");
        if (request.getStatus() != RequestStatus.DEPOSIT_CONFIRMED || request.getLandlordCancelledAt() != null
                || invoices.existsByViewingRequestId(id))
            throw CustomException.conflict("Lịch đã hủy, chưa duyệt cọc hoặc đã gộp cọc vào hóa đơn.");
        // Keep the deposit in the wallet until an administrator confirms the actual refund.
        request.setLandlordCancelledAt(java.time.LocalDateTime.now(PaymentTerms.ZONE));
        request.setStageDeadline(null);
        request.setRejectReason(BookingHistory.reason(request, reason, "Chủ trọ hủy lịch đã có cọc."));
        history.add(request, Kind.OWNER_CANCELLED, Actor.LANDLORD);
        reputation.viewingPenalty(request, ReputationEvent.CANCELLED_VIEWING);
        notificationService.sendNotification(request.getTenant(), "Chủ trọ đã hủy lịch LH" + id,
                request.getRejectReason() + " Sàn đang giữ cọc chờ hoàn lại cho bạn.", "/tenant/requests");
        for (var admin : userRepository.findByRole(UserRole.ADMIN))
            notificationService.sendNotification(admin, "Cần hoàn cọc LH" + id,
                    "Chủ trọ đã hủy giao dịch có cọc.", "/admin/wallet");
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RentalRequestResponse> getLandlordRequests(String email, RequestStatus status, Pageable pageable) {
        User landlord = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));
        return rentalRequestRepository.findAllByLandlord(landlord, status, pageable)
                .map(commonRentalRequestService::mapToResponse);
    }

    @Override
    @Transactional
    public RentalRequestResponse updateRequestStatus(String email, Long id, String statusStr, String rejectReason) {
        User landlord = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        RentalRequest request = "ACCEPTED".equalsIgnoreCase(statusStr) ? guard.lock(id)
                : rentalRequestRepository.findLockedById(id)
                  .orElseThrow(() -> CustomException.notFound("Không tìm thấy yêu cầu thuê phòng"));

        if (landlord.getRole() != UserRole.ADMIN && (landlord.getRole() != UserRole.LANDLORD
                || !request.getRoom().getLandlord().getId().equals(landlord.getId()))) {
            throw CustomException.forbidden("Bạn không sở hữu phòng trọ liên quan đến yêu cầu này");
        }

        RequestStatus newStatus;
        try {
            newStatus = RequestStatus.valueOf(statusStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw CustomException.invalid("Trạng thái yêu cầu không hợp lệ");
        }

        if (newStatus != RequestStatus.ACCEPTED && newStatus != RequestStatus.REJECTED) {
            throw CustomException.invalid("Chủ trọ chỉ được phép Chấp nhận (ACCEPTED) hoặc Từ chối (REJECTED) yêu cầu xem phòng");
        }

        if (request.getStatus() != RequestStatus.PENDING) {
            throw CustomException.conflict("Yêu cầu này đã được xử lý rồi");
        }

        if (request.getStageDeadline() != null && !java.time.Instant.now().isBefore(request.getStageDeadline()))
            throw CustomException.conflict("Yêu cầu đã hết hạn.");
        if (newStatus == RequestStatus.ACCEPTED && request.getHoldStage() == ra.demo.model.enums.HoldStage.INTERESTED)
            throw CustomException.conflict("Vui lòng dùng chức năng Duyệt giữ phòng.");
        if (newStatus == RequestStatus.ACCEPTED && request.getHoldStage() != null
                && (request.getRoom().getStatus() != ra.demo.model.enums.RoomStatus.DISPLAYING
                || !java.time.Instant.now().isBefore(request.getViewingAt())))
            throw CustomException.conflict("Phòng không còn trống hoặc đã qua giờ hẹn. Vui lòng hẹn lại.");
        if (newStatus == RequestStatus.ACCEPTED) guard.requireAvailable(request);
        if (landlord.getRole() == UserRole.LANDLORD) activity.recordFirst(request, true);
        request.setStageDeadline(null);
        request.setStatus(newStatus);

        if (newStatus == RequestStatus.ACCEPTED) {
            notificationService.sendNotification(
                    request.getTenant(),
                    "Đã duyệt lịch xem phòng",
                    (request.getHoldStage() == null ? "Chủ trọ đã duyệt lịch tại " :
                            "Xem miễn phí. Mở lịch để xem địa chỉ và liên hệ chủ trọ tại ") + request.getRoom().getRoomName(),
                    "/tenant/requests"
            );

        } else if (newStatus == RequestStatus.REJECTED) {
            request.setRejectReason(BookingHistory.reason(request,rejectReason,"Chủ trọ từ chối yêu cầu."));

            notificationService.sendNotification(
                    request.getTenant(),
                    "Yêu cầu thuê phòng bị từ chối",
                    "Yêu cầu thuê phòng của bạn tại: " + request.getRoom().getRoomName() + " đã bị từ chối. Lý do: " + request.getRejectReason(),
                    "/tenant/requests"
            );
        }

        history.add(request, newStatus == RequestStatus.ACCEPTED ? Kind.VIEWING_APPROVED : Kind.REJECTED,
                landlord.getRole() == UserRole.ADMIN ? Actor.ADMIN : Actor.LANDLORD);
        RentalRequest saved = rentalRequestRepository.save(request);
        return commonRentalRequestService.mapToResponse(saved);
    }
}
