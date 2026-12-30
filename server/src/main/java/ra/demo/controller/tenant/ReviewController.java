package ra.demo.controller.tenant;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.request.ReplyRequest;
import ra.demo.model.dto.request.ReviewRequest;
import ra.demo.model.dto.response.ReviewResponse;
import ra.demo.service.tenant.ReviewService;

import java.security.Principal;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import ra.demo.security.CustomUserDetails;

@RestController
@RequestMapping("/api/reviews")
@RequiredArgsConstructor
public class ReviewController {

    private final ReviewService reviewService;

    @PostMapping("/room/{roomId}")
    @PreAuthorize("hasRole('TENANT')")
    public ReviewResponse addReview(Principal principal, @PathVariable Long roomId,
                                    @Valid @RequestBody ReviewRequest request) {
        return ReviewResponse.forPublic(reviewService.addReview(principal.getName(),roomId,request));
    }

    @PutMapping("/{reviewId}/reply")
    @PreAuthorize("hasRole('LANDLORD')")
    public ReviewResponse replyToReview(Principal principal, @PathVariable Long reviewId,
                                        @Valid @RequestBody ReplyRequest request) {
        return ReviewResponse.forPublic(reviewService.replyToReview(principal.getName(),reviewId,request));
    }

    @GetMapping("/room/{roomId}")
    public List<ReviewResponse> getRoomReviews(@PathVariable Long roomId) {
        return reviewService.getReviewsForRoom(roomId);
    }

    @GetMapping("/eligible/{roomId}")
    @PreAuthorize("hasRole('TENANT')")
    public List<Long> eligible(@AuthenticationPrincipal CustomUserDetails actor,@PathVariable Long roomId) {
        return reviewService.eligible(actor.getUser().getId(),roomId);
    }
}
