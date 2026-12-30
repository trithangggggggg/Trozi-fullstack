package ra.demo.controller.landlord;

import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import ra.demo.model.dto.request.BookingNote;

import org.springframework.data.domain.Page;
import ra.demo.model.enums.RequestStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.service.landlord.LandlordRentalRequestService;

import java.security.Principal;

@RestController
@RequestMapping("/api/rental-requests")
@PreAuthorize("hasAnyRole('LANDLORD', 'ADMIN')")
@RequiredArgsConstructor
public class LandlordRentalRequestController {

    private final LandlordRentalRequestService landlordRentalRequestService;

    @PutMapping("/{id}/cancel-paid-viewing")
    @PreAuthorize("hasRole('LANDLORD')")
    public void cancelPaidViewing(Principal actor, @PathVariable Long id,
                                  @Valid @RequestBody(required=false) BookingNote note) {
        landlordRentalRequestService.cancelPaidViewing(actor.getName(), id, note == null ? null : note.reason());
    }

    @GetMapping("/landlord")
    public ResponseEntity<?> getLandlordRequests(
            Principal principal,
            @RequestParam(value = "status", required = false) RequestStatus status,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt","id").descending());
        Page<RentalRequestResponse> requests = landlordRentalRequestService.getLandlordRequests(principal.getName(), status, pageable);
        return ResponseEntity.ok(requests);
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> updateRequestStatus(
            Principal principal,
            @PathVariable Long id,
            @RequestParam("status") String status,
            @RequestParam(value = "rejectReason", required = false) String rejectReason,
            @Valid @RequestBody(required=false) BookingNote note) {
        RentalRequestResponse request = landlordRentalRequestService.updateRequestStatus(principal.getName(), id, status,
                note == null ? rejectReason : note.reason());
        return ResponseEntity.ok(request);
    }
}
