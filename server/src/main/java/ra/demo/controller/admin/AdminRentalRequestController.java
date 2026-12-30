package ra.demo.controller.admin;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.service.admin.AdminRentalRequestService;

import java.security.Principal;

@RestController
@RequestMapping("/api/rental-requests")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminRentalRequestController {

    private final AdminRentalRequestService adminRentalRequestService;

    @PutMapping("/{id}/admin-confirm-deposit")
    public ResponseEntity<?> adminConfirmDeposit(
            Principal principal,
            @PathVariable Long id) {
        RentalRequestResponse response = adminRentalRequestService.adminConfirmDeposit(principal.getName(), id);
        return ResponseEntity.ok(response);
    }
}
