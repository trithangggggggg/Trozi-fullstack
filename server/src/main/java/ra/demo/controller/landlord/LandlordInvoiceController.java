package ra.demo.controller.landlord;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import java.util.List;
import ra.demo.model.dto.response.InvoiceContractOption;
import ra.demo.model.enums.InvoiceStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.request.InvoiceRequest;
import ra.demo.model.dto.response.InvoiceResponse;
import ra.demo.security.CustomUserDetails;
import ra.demo.service.landlord.LandlordInvoiceService;
import ra.demo.service.landlord.MonthlyBillingService;
import ra.demo.util.SecurityUtils;

@RestController
@RequestMapping("/api/v1/invoices")
@RequiredArgsConstructor
public class LandlordInvoiceController {

    private final LandlordInvoiceService landlordInvoiceService;
    private final MonthlyBillingService monthly;

    @GetMapping("/landlord/meters")
    @PreAuthorize("hasRole('LANDLORD')")
    public List<MonthlyBillingService.Row> meters(@RequestParam int month, @RequestParam int year) {
        return monthly.worksheet(SecurityUtils.getCurrentUser().getUser().getId(), month, year);
    }

    @GetMapping("/landlord/receivables")
    @PreAuthorize("hasRole('LANDLORD')")
    public MonthlyBillingService.Ledger ledger() {
        return monthly.ledger(SecurityUtils.getCurrentUser().getUser().getId());
    }

    @PostMapping("/landlord/batch/preview")
    @PreAuthorize("hasRole('LANDLORD')")
    public List<MonthlyBillingService.Quote> preview(@Valid @RequestBody MonthlyBillingService.Batch batch) {
        return monthly.preview(SecurityUtils.getCurrentUser().getUser().getId(), batch);
    }

    @PostMapping("/landlord/batch")
    @PreAuthorize("hasRole('LANDLORD')")
    public List<Long> issue(@Valid @RequestBody MonthlyBillingService.Batch batch) {
        return monthly.issue(SecurityUtils.getCurrentUser().getUser().getId(), batch);
    }

    @GetMapping("/landlord/contracts")
    @PreAuthorize("hasRole('LANDLORD')")
    public List<InvoiceContractOption> invoiceOptions() {
        return landlordInvoiceService.invoiceOptions(SecurityUtils.getCurrentUser().getUser().getId());
    }

    @PostMapping("/landlord")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<InvoiceResponse> generateInvoice(@Valid @RequestBody InvoiceRequest request) {
        CustomUserDetails user = SecurityUtils.getCurrentUser();
        return ResponseEntity.ok(landlordInvoiceService.generateInvoice(user.getUser().getId(), request));
    }

    @GetMapping("/landlord")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<Page<InvoiceResponse>> getLandlordInvoices(
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) InvoiceStatus status,
            @RequestParam(defaultValue = "") String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        CustomUserDetails user = SecurityUtils.getCurrentUser();
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.clamp(size, 1, 1000), Sort.by("createdAt", "id").descending());
        return ResponseEntity.ok(landlordInvoiceService.getLandlordInvoices(user.getUser().getId(), month, year, status, search, pageable));
    }

    @PutMapping("/landlord/{id}")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<InvoiceResponse> updateInvoice(
            @PathVariable Long id,
            @Valid @RequestBody InvoiceRequest request) {
        CustomUserDetails user = SecurityUtils.getCurrentUser();
        return ResponseEntity.ok(landlordInvoiceService.updateInvoice(user.getUser().getId(), id, request));
    }

    @DeleteMapping("/landlord/{id}")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<Void> deleteInvoice(@PathVariable Long id, @RequestParam(required = false) Long version) {
        CustomUserDetails user = SecurityUtils.getCurrentUser();
        landlordInvoiceService.deleteInvoice(user.getUser().getId(), id, version);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/pay")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<Void> markAsPaid(@PathVariable Long id) {
        CustomUserDetails user = SecurityUtils.getCurrentUser();
        landlordInvoiceService.markAsPaid(user.getUser().getId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/landlord/revenue-stats")
    @PreAuthorize("hasRole('LANDLORD')")
    public ResponseEntity<?> getRevenueStats(@RequestParam(required = false) Integer year) {
        CustomUserDetails user = SecurityUtils.getCurrentUser();
        return ResponseEntity.ok(landlordInvoiceService.getRevenueStats(user.getUser().getId(), year));
    }
}

