package ra.demo.service.tenant;

import lombok.RequiredArgsConstructor;

import ra.demo.exception.CustomException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.dto.request.ReplyRequest;
import ra.demo.model.dto.request.ReviewRequest;
import ra.demo.model.entity.Review;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.entity.Contract;
import ra.demo.model.dto.response.ReviewResponse;
import ra.demo.service.common.PaymentTerms;
import ra.demo.repository.ReviewRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;
import ra.demo.repository.ContractRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ReviewService {

    private final ReviewRepository reviewRepository;
    private final ra.demo.service.common.ReputationService reputation;
    private final UserRepository userRepository;
    private final RoomRepository roomRepository;
    private final ra.demo.service.common.ContactAccessService access;

    @Transactional(readOnly=true)
    public List<Long> eligible(Long tenant,Long room) {
        return contractRepository.reviewableIds(tenant,room,java.time.LocalDate.now(PaymentTerms.ZONE));
    }

    private final ContractRepository contractRepository;
    private final ra.demo.service.common.NotificationService notifications;

    @Transactional
    public Review addReview(String email, Long roomId, ReviewRequest request) {
        User tenant = userRepository.findLockedByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> new CustomException("Không tìm thấy thông tin phòng trọ",404));

        var options = eligible(tenant.getId(),roomId);
        Long id = request.getContractId();
        if (id == null && !options.isEmpty()) id = options.getFirst();
        if (id == null || !options.contains(id))
            throw new CustomException("Cần hợp đồng đã kết thúc, có xác nhận thực thuê và chưa đánh giá.",409);
        Contract contract = contractRepository.findLockedById(id)
                .orElseThrow(() -> new CustomException("Không tìm thấy hợp đồng.",404));
        if (!eligible(tenant.getId(),roomId).contains(contract.getId()))
            throw new CustomException("Hợp đồng không còn đủ điều kiện đánh giá.",409);
        if (request.getRating()==null || request.getRating()<1 || request.getRating()>5)
            throw new CustomException("Chọn từ 1 đến 5 sao.",400);

        Review review = Review.builder()
                .contract(contract)
                .tenant(tenant)
                .room(room)
                .rating(request.getRating())
                .verifiedStay(true)
                .comment(request.getComment()==null ? null : request.getComment().strip())
                .build();

        reviewRepository.save(review);
        reputation.reviewed(review);
        notifications.sendNotification(room.getLandlord(), "Đánh giá mới", "Phòng " + room.getRoomName()
                + " vừa nhận đánh giá " + review.getRating() + " sao.", "/landlord/reviews");
        return review;
    }

    @Transactional
    public Review replyToReview(String email, Long reviewId, ReplyRequest request) {
        User landlord = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        Review review = reviewRepository.findLockedById(reviewId)
                .orElseThrow(() -> new CustomException("Không tìm thấy thông tin đánh giá",404));

        if (!review.getRoom().getLandlord().getId().equals(landlord.getId())) {
            throw new CustomException("Bạn không sở hữu phòng trọ liên quan đến đánh giá này",403);
        }

        if (review.getReplyContent() != null && !review.getReplyContent().isBlank())
            throw new CustomException("Đánh giá đã có phản hồi. Vui lòng tải lại.", 409);
        if (request.getReplyContent() == null || request.getReplyContent().isBlank())
            throw new CustomException("Vui lòng nhập phản hồi.",400);
        review.setReplyContent(request.getReplyContent().strip());
        notifications.sendNotification(review.getTenant(), "Chủ trọ đã phản hồi đánh giá",
                "Xem phản hồi tại " + review.getRoom().getRoomName(), "/rooms/" + review.getRoom().getId() + "#review-" + reviewId);
        review.setRepliedAt(LocalDateTime.now());

        return reviewRepository.save(review);
    }

    @Transactional(readOnly=true)
    public List<ReviewResponse> getReviewsForRoom(Long roomId) {
        // Keep this public collection empty for both missing and inaccessible listings.
        Room room = roomRepository.findById(roomId).orElse(null);
        if (room == null) return List.of();
        if ((room.getStatus()!=ra.demo.model.enums.RoomStatus.DISPLAYING || Boolean.TRUE.equals(room.getHiddenByAdmin())
                || room.getLandlord().getStatus()!=ra.demo.model.enums.UserStatus.ACTIVE) && !access.canViewRoom(room))
            return List.of();
        return reviewRepository.findAllByRoomIdOrderByCreatedAtDesc(roomId).stream()
                .map(ReviewResponse::forPublic).toList();
    }

    public Page<Review> getAllReviewsForAdmin(String email, String search, Integer rating, Pageable pageable) {
        User admin = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        if (admin.getRole() != ra.demo.model.enums.UserRole.ADMIN) {
            throw CustomException.forbidden("Chỉ Admin mới có quyền truy cập");
        }

        return reviewRepository.searchReviews(search, rating, pageable);
    }

    @Transactional
    public void deleteReviewByAdmin(String email, Long id) {
        User admin = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin tài khoản"));

        if (admin.getRole() != ra.demo.model.enums.UserRole.ADMIN) {
            throw CustomException.forbidden("Chỉ Admin mới có quyền truy cập");
        }

        Review review = reviewRepository.findLockedById(id).orElseThrow(() -> CustomException.notFound("Không tìm thấy đánh giá"));
        notifications.sendNotification(review.getTenant(), "Đánh giá đã được kiểm duyệt",
                "Đánh giá tại " + review.getRoom().getRoomName() + " đã được gỡ.", "/tenant/contracts");
        reviewRepository.delete(review);
    }
}


