package ra.demo.controller.common;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ra.demo.security.CustomUserDetails;
import ra.demo.service.common.RecommendationService;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
public class RecommendationController {
    private final RecommendationService recommendations;

    @PreAuthorize("hasRole('TENANT')")
    @GetMapping("/tenant/recommendations")
    public RecommendationService.Suggestions forTenant(@AuthenticationPrincipal CustomUserDetails actor,
                                                        @RequestParam(required = false) Long searchId) {
        return recommendations.forTenant(actor.getUser().getId(), searchId);
    }

    @GetMapping("/public/rooms/{roomId}/similar")
    public RecommendationService.Suggestions similar(@PathVariable Long roomId) {
        return recommendations.similar(roomId);
    }
}
