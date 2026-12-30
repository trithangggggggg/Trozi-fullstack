package ra.demo.controller.common;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.security.CustomUserDetails;
import ra.demo.service.common.RoomWaitService;
import ra.demo.service.common.SavedSearchService;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api")
@PreAuthorize("hasRole('TENANT')")
public class DiscoveryController {
    private final RoomWaitService waits;
    private final SavedSearchService saved;

    @GetMapping("/tenant/room-waits")
    public List<RoomWaitService.Ticket> mine(@AuthenticationPrincipal CustomUserDetails actor) {
        return waits.mine(actor.getUser().getId());
    }

    @PutMapping("/tenant/room-waits/{room}")
    public RoomWaitService.Ticket join(@AuthenticationPrincipal CustomUserDetails actor,@PathVariable Long room) {
        return waits.join(actor.getUser().getId(),room);
    }

    @DeleteMapping("/tenant/room-waits/{room}")
    public void leave(@AuthenticationPrincipal CustomUserDetails actor,@PathVariable Long room) {
        waits.leave(actor.getUser().getId(),room);
    }

    @PreAuthorize("hasRole('LANDLORD')")
    @PutMapping("/landlord/rooms/{room}/availability")
    public void confirm(@AuthenticationPrincipal CustomUserDetails actor,@PathVariable Long room) {
        waits.confirmAvailable(actor.getUser().getId(),room);
    }

    public record Save(String name,boolean alerts,RoomCriteria filters) {}

    @GetMapping("/tenant/saved-searches")
    public List<SavedSearchService.View> saved(@AuthenticationPrincipal CustomUserDetails actor) {
        return saved.mine(actor.getUser().getId());
    }

    @PostMapping("/tenant/saved-searches")
    public SavedSearchService.View save(@AuthenticationPrincipal CustomUserDetails actor,@RequestBody Save body) {
        return saved.create(actor.getUser().getId(),body.name(),body.filters(),body.alerts());
    }

    @PutMapping("/tenant/saved-searches/{id}")
    public SavedSearchService.View toggle(@AuthenticationPrincipal CustomUserDetails actor,@PathVariable Long id,
                                          @RequestParam boolean alerts) {
        return saved.toggle(actor.getUser().getId(),id,alerts);
    }

    @DeleteMapping("/tenant/saved-searches/{id}")
    public void remove(@AuthenticationPrincipal CustomUserDetails actor,@PathVariable Long id) {
        saved.remove(actor.getUser().getId(),id);
    }
}
