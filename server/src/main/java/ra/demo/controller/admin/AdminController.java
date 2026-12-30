package ra.demo.controller.admin;

import jakarta.validation.Valid;
import java.io.IOException;
import java.security.Principal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.request.RoomRequest;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.model.dto.response.RentalRequestResponse;
import ra.demo.model.dto.response.RoomResponse;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.service.AmenityService;
import ra.demo.service.ReportService;
import ra.demo.service.admin.AdminOverviewService;
import ra.demo.service.admin.AdminRentalRequestService;
import ra.demo.service.admin.AdminRevenueService;
import ra.demo.service.admin.AdminRoomService;
import ra.demo.service.common.AuditLogService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.tenant.ReviewService;
import ra.demo.util.FileValidationUtils;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminController {

    private final AdminRoomService roomService;
    private final ReportService reportService;
    private final AmenityService amenityService;
    private final ReviewService reviewService;
    private final AdminRentalRequestService rentalRequestService;
    private final AuditLogService auditLogService;
    private final AdminRevenueService adminRevenueService;
    private final AdminOverviewService overview;

    // --- Room checking ---
    @GetMapping("/rooms")
    public ResponseEntity<?> getAllRooms(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "landlordId", required = false) Long landlordId,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Page<RoomResponse> rooms = roomService.searchAllRoomsForAdmin(status, landlordId, search, pageable);
        return ResponseEntity.ok(rooms);
    }

    @PatchMapping("/rooms/{id}")
    public ResponseEntity<?> updateListing(@PathVariable Long id, @Valid @RequestBody RoomRequest request) {
        return ResponseEntity.ok(roomService.updateListing(id, request));
    }

    @PutMapping("/rooms/{id}/status")
    public ResponseEntity<?> changeRoomStatusByAdmin(
            Principal principal,
            @PathVariable Long id,
            @RequestParam("status") String statusStr) {
        RoomResponse response = roomService.changeRoomStatus(principal.getName(), id, statusStr);
        return ResponseEntity.ok(response);
    }

    @DeleteMapping("/rooms/{id}/ban-landlord")
    public ResponseEntity<?> deleteRoomAndBanLandlord(Principal principal, @PathVariable Long id) {
        roomService.deleteRoomAndBanLandlord(principal.getName(), id);
        return ResponseEntity.ok(new ApiResponse(true, "Đã xóa phòng trọ và khóa tài khoản chủ trọ"));
    }

    // --- Reports handling ---
    @GetMapping("/reports")
    public ResponseEntity<?> getAllReports(
            Principal principal,
            @RequestParam(value = "status", required = false) ReportStatus status,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        var reports = reportService.getAllReports(principal.getName(), search, status, pageable);
        return ResponseEntity.ok(reports);
    }

    @GetMapping("/reports/{id}/lock-impact")
    public long lockImpact(Principal principal, @PathVariable Long id) {
        return reportService.lockImpact(principal.getName(), id);
    }

    @PutMapping("/reports/{id}")
    public ReportService.AdminReport resolveReport(Principal principal, @PathVariable Long id,
            @RequestBody(required = false) ReportService.Decision body,
            @RequestParam(required = false) ReportStatus status,
            @RequestParam(required = false) String note,
            @RequestParam(defaultValue = "false") boolean lockLandlord) {
        return reportService.resolveReport(principal.getName(), id, body != null ? body :
                new ReportService.Decision(status, note, null, lockLandlord, null));
    }

    @DeleteMapping("/reports/{id}")
    public ResponseEntity<?> deleteReport(Principal principal, @PathVariable Long id) {
        reportService.deleteReport(principal.getName(), id);
        return ResponseEntity.ok(new ApiResponse(true, "Xóa báo cáo thành công"));
    }

    // --- Amenities CRUD ---
    @PostMapping("/amenities")
    public ResponseEntity<?> createAmenity(Principal principal, @Valid @RequestBody Amenity amenity) {
        Amenity created = amenityService.createAmenity(principal.getName(), amenity);
        return ResponseEntity.ok(created);
    }

    @PutMapping("/amenities/{id}")
    public ResponseEntity<?> updateAmenity(Principal principal, @PathVariable Long id, @Valid @RequestBody Amenity amenity) {
        Amenity updated = amenityService.updateAmenity(principal.getName(), id, amenity);
        return ResponseEntity.ok(updated);
    }

    @DeleteMapping("/amenities/{id}")
    public ResponseEntity<?> deleteAmenity(Principal principal, @PathVariable Long id) {
        amenityService.deleteAmenity(principal.getName(), id);
        return ResponseEntity.ok(new ApiResponse(true, "Xóa tiện nghi thành công"));
    }

    // --- Reviews Management ---
    @GetMapping("/reviews")
    public ResponseEntity<?> getAllReviews(
            Principal principal,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "rating", required = false) Integer rating,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Page<Review> reviews = reviewService.getAllReviewsForAdmin(principal.getName(), search, rating, pageable);
        return ResponseEntity.ok(reviews);
    }

    @DeleteMapping("/reviews/{id}")
    public ResponseEntity<?> deleteReview(Principal principal, @PathVariable Long id) {
        reviewService.deleteReviewByAdmin(principal.getName(), id);
        return ResponseEntity.ok(new ApiResponse(true, "Xóa đánh giá thành công"));
    }

    // --- Rental Requests Management ---
    @GetMapping("/rental-requests")
    public ResponseEntity<?> getAllRentalRequests(
            Principal principal,
            @RequestParam(required = false) ra.demo.model.enums.HoldStage stage,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "status", required = false) String statusStr,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        RequestStatus status = null;
        if (statusStr != null && !statusStr.isEmpty() && !statusStr.equalsIgnoreCase("ALL")) {
            status = RequestStatus.valueOf(statusStr.toUpperCase(java.util.Locale.ROOT));
        }

        Pageable pageable = PageRequest.of(page, size, Sort.by("createdAt").descending());
        Page<RentalRequestResponse> requests = rentalRequestService.getAdminRequests(principal.getName(), search, status, stage, pageable);
        return ResponseEntity.ok(requests);
    }

    @GetMapping("/wallet")
    public ResponseEntity<?> getWalletSummary(
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size) {
        var pageable = PageRequest.of(page, size, Sort.by("createdAt", "id").descending());
        return ResponseEntity.ok(overview.wallet(pageable));
    }

    @GetMapping("/dashboard/summary")
    public ResponseEntity<?> getDashboardSummary() {
        return ResponseEntity.ok(overview.dashboard());
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<?> getAuditLogs(
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size) {
        int safeSize = FileValidationUtils.clampPageSize(size);
        Pageable pageable = PageRequest.of(Math.max(0, page), safeSize);
        return ResponseEntity.ok(auditLogService.getRecentLogs(pageable));
    }

    @GetMapping("/revenue/analytics")
    public ResponseEntity<?> getRevenueAnalytics(@RequestParam(value = "year", required = false) Integer year) {
        return ResponseEntity.ok(adminRevenueService.getRevenueAnalytics(year));
    }

    @GetMapping("/revenue/export")
    public ResponseEntity<byte[]> exportRevenueToExcel(@RequestParam(value = "year", required = false) Integer year) throws IOException {
        int reportYear = year != null ? year : LocalDate.now(PaymentTerms.ZONE).getYear();
        byte[] excelData = adminRevenueService.exportRevenueToExcel(reportYear);
        return ResponseEntity.ok()
                .header("Content-Disposition", "attachment; filename=Bao_Cao_Vi_Coc_" + reportYear + ".xlsx")
                .header("Content-Type", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .body(excelData);
    }
}



