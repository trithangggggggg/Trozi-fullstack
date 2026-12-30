package ra.demo.controller.tenant;

import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import ra.demo.model.dto.request.BookingNote;
import ra.demo.service.common.BookingHistory;
import ra.demo.security.CustomUserDetails;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.model.dto.request.RentalRequestDto;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.model.entity.RentalRequest;
import ra.demo.service.common.CommonRentalRequestService;
import ra.demo.service.tenant.TenantRentalRequestService;

import java.security.Principal;

@RestController
@RequestMapping("/api/rental-requests")
@RequiredArgsConstructor
public class TenantRentalRequestController {

    private final TenantRentalRequestService tenantRentalRequestService;
    private final CommonRentalRequestService commonRentalRequestService;
    private final ra.demo.service.common.ViewingHoldService holds;
    private final BookingHistory history;

    @GetMapping("/{id}/history")
    @PreAuthorize("hasAnyRole('TENANT', 'LANDLORD', 'ADMIN')")
    public BookingHistory.Timeline history(@PathVariable Long id, @AuthenticationPrincipal CustomUserDetails actor) {
        return history.get(id,actor.getUser());
    }

    @PutMapping("/{id}/hold")
    @PreAuthorize("hasAnyRole('TENANT', 'LANDLORD', 'ADMIN')")
    public void changeHold(Principal principal, @PathVariable Long id,
                           @RequestParam ra.demo.service.common.ViewingHoldService.Action action,
                           @RequestParam(required = false) String time,
                           @Valid @RequestBody(required=false) BookingNote note) {
        holds.act(principal.getName(), id, action, time, note == null ? null : note.reason());
    }

    @PostMapping("/{roomId}")
    @PreAuthorize("hasRole('TENANT')")
    public ResponseEntity<?> createRentalRequest(
            Principal principal,
            @PathVariable Long roomId,
            @Valid @RequestBody RentalRequestDto dto) {
        RentalRequest request = tenantRentalRequestService.createRequest(principal.getName(), roomId, dto);
        return ResponseEntity.ok(commonRentalRequestService.mapToResponse(request));
    }

    @GetMapping("/my-requests")
    @PreAuthorize("hasRole('TENANT')")
    public ResponseEntity<?> getMyRequests(
            Principal principal,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt","id").descending());
        Page<RentalRequestResponse> requests = tenantRentalRequestService.getMyRequests(principal.getName(), pageable);
        return ResponseEntity.ok(requests);
    }

    @PutMapping("/{id}/cancel")
    @PreAuthorize("hasRole('TENANT')")
    public ResponseEntity<?> cancelRequest(
            Principal principal,
            @PathVariable Long id, @Valid @RequestBody(required=false) BookingNote note) {
        RentalRequest request = tenantRentalRequestService.cancelRequest(principal.getName(), id,
                note == null ? null : note.reason());
        return ResponseEntity.ok(commonRentalRequestService.mapToResponse(request));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> deleteRequest(
            Principal principal,
            @PathVariable Long id) {
        tenantRentalRequestService.deleteRequest(principal.getName(), id);
        return ResponseEntity.ok(new ApiResponse(true, "Đã ẩn lịch hẹn khỏi danh sách"));
    }

    @PutMapping("/{id}/tenant-confirm-deposit")
    @PreAuthorize("hasRole('TENANT')")
    public ResponseEntity<?> tenantConfirmDeposit(
            Principal principal,
            @PathVariable Long id) {
        RentalRequestResponse response = tenantRentalRequestService.tenantConfirmDeposit(principal.getName(), id);
        return ResponseEntity.ok(response);
    }
}
