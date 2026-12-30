package ra.demo.controller.common;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.service.common.CommonRentalRequestService;

import java.security.Principal;

@RestController
@RequestMapping("/api/rental-requests")
@RequiredArgsConstructor
public class CommonRentalRequestController {

    private final CommonRentalRequestService commonRentalRequestService;

    @GetMapping("/{id}")
    public ResponseEntity<?> getRequestById(
            Principal principal,
            @PathVariable Long id) {
        RentalRequestResponse response = commonRentalRequestService.getRequestById(principal.getName(), id);
        return ResponseEntity.ok(response);
    }
}
