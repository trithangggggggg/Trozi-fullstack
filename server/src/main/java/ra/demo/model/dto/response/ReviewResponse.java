package ra.demo.model.dto.response;

import lombok.Builder;
import lombok.Data;
import ra.demo.model.entity.Review;
import ra.demo.util.RoomPrivacy;

import java.time.LocalDateTime;

@Data
@Builder
public class ReviewResponse {

    private Long id;

    private Long roomId;

    private String roomName;

    private Long tenantId;

    private String tenantName;

    private String tenantAvatar;

    private TenantSummary tenant;

    private Integer rating;

    private boolean verifiedStay;

    private String comment;

    private String replyContent;

    private LocalDateTime createdAt;

    private LocalDateTime repliedAt;

    @Data
    @Builder
    public static class TenantSummary {
        private Long id;
        private String fullName;
        private String avatar;
    }

    public static ReviewResponse forPublic(Review review) {
        var room = review.getRoom();
        return ReviewResponse.builder().id(review.getId()).roomId(room.getId())
                .roomName(RoomPrivacy.publicText(room.getRoomName(), room.getAddress()))
                .tenantName("Người thuê").tenant(TenantSummary.builder().fullName("Người thuê").build())
                .comment(RoomPrivacy.publicText(review.getComment(), room.getAddress()))
                .replyContent(RoomPrivacy.publicText(review.getReplyContent(), room.getAddress()))
                .rating(review.getRating()).verifiedStay(review.isVerifiedStay())
                .createdAt(review.getCreatedAt()).repliedAt(review.getRepliedAt()).build();
    }

    public static ReviewResponse fromEntity(Review review) {
        TenantSummary tenantSummary = review.getTenant() != null
                ? TenantSummary.builder()
                    .id(review.getTenant().getId())
                    .fullName(review.getTenant().getFullName())
                    .avatar(review.getTenant().getAvatar())
                    .build()
                : null;

        return ReviewResponse.builder()
                .id(review.getId())
                .roomId(review.getRoom() != null ? review.getRoom().getId() : null)
                .roomName(review.getRoom() != null ? review.getRoom().getRoomName() : null)
                .tenantId(review.getTenant() != null ? review.getTenant().getId() : null)
                .tenantName(review.getTenant() != null ? review.getTenant().getFullName() : null)
                .tenantAvatar(review.getTenant() != null ? review.getTenant().getAvatar() : null)
                .tenant(tenantSummary)
                .rating(review.getRating())
                .verifiedStay(review.isVerifiedStay())
                .comment(review.getComment())
                .replyContent(review.getReplyContent())
                .createdAt(review.getCreatedAt())
                .repliedAt(review.getRepliedAt())
                .build();
    }
}
