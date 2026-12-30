package ra.demo.service.admin;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.enums.RequestStatus;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.repository.ReportRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;
import ra.demo.service.common.CommonRentalRequestService;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminOverviewService {
    private final AdminRevenueService revenue;
    private final RentalRequestRepository requests;
    private final CommonRentalRequestService bookingDetails;
    private final UserRepository users;
    private final RoomRepository rooms;
    private final ContractRepository contracts;
    private final ReportRepository reports;

    @Value("${admin.viewing-deposit:50000}")
    private double viewingDeposit;

    public Map<String, Object> wallet(Pageable pageable) {
        var statuses = List.of(RequestStatus.DEPOSIT_CONFIRMED, RequestStatus.DEPOSIT_SUBMITTED,
                RequestStatus.DISBURSED, RequestStatus.REFUNDED);
        var history = requests.findByStatusIn(statuses, pageable).map(bookingDetails::mapToResponse);
        var wallet = new LinkedHashMap<>(revenue.getWalletSummary());
        wallet.put("history", history);
        wallet.put("viewingDeposit", viewingDeposit);
        wallet.put("confirmedAmount", wallet.get("holdingDepositAmount"));
        wallet.put("pendingAmount", wallet.get("pendingDepositAmount"));
        return wallet;
    }

    public record Dashboard(long totalUsers, long totalRooms, long totalContracts, long totalReports,
                            long confirmedDepositCount, long pendingDepositCount,
                            double confirmedDepositAmount, double pendingDepositAmount) {}

    public Dashboard dashboard() {
        var totals = ViewingDepositSummary.read(requests, viewingDeposit);
        return new Dashboard(users.count(), rooms.count(), contracts.count(), reports.count(),
                totals.confirmedCount(), totals.pendingCount(), totals.confirmedAmount(), totals.pendingAmount());
    }
}
