package ra.demo.controller.common;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import ra.demo.security.CustomUserDetails;
import ra.demo.service.common.LeaseService;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/contracts/{id}/lease")
public class LeaseController {
    private final LeaseService service;

    @GetMapping
    @PreAuthorize("hasAnyRole('TENANT','LANDLORD','ADMIN')")
    public ResponseEntity<LeaseService.History> history(@PathVariable Long id, @AuthenticationPrincipal CustomUserDetails actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.history(id,actor.getUser()));
    }

    @GetMapping("/{event}/photos")
    @PreAuthorize("hasAnyRole('TENANT','LANDLORD','ADMIN')")
    public ResponseEntity<List<String>> photos(@PathVariable Long id,@PathVariable Long event,
                                                @AuthenticationPrincipal CustomUserDetails actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.photos(id,event,actor.getUser()));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('TENANT','LANDLORD')")
    public LeaseService.Entry propose(@PathVariable Long id,@AuthenticationPrincipal CustomUserDetails actor,
                                      @RequestBody LeaseService.Proposal body) {
        return service.propose(id,actor.getUser(),body);
    }

    @PutMapping("/{event}")
    @PreAuthorize("hasAnyRole('TENANT','LANDLORD')")
    public LeaseService.Entry decide(@PathVariable Long id,@PathVariable Long event,
                                     @AuthenticationPrincipal CustomUserDetails actor,
                                     @RequestBody LeaseService.Decision decision) {
        return service.decide(id,event,actor.getUser(),decision);
    }
}
