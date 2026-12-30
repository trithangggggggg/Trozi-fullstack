package ra.demo.service.admin;

import java.util.List;
import ra.demo.model.enums.RequestStatus;
import ra.demo.repository.RentalRequestRepository;

public record ViewingDepositSummary(long confirmedCount, double confirmedAmount,
                                    long pendingCount, double pendingAmount, double refundedAmount) {
    public static ViewingDepositSummary read(RentalRequestRepository requests, double fallback) {
        var stages = List.of(RequestStatus.DEPOSIT_CONFIRMED, RequestStatus.DEPOSIT_SUBMITTED, RequestStatus.REFUNDED);
        long confirmedCount = 0, pendingCount = 0;
        double confirmed = 0, pending = 0, refunded = 0;
        for (var group : requests.depositGroups(stages, fallback)) {
            switch (group.getStage()) {
                case DEPOSIT_CONFIRMED -> {
                    confirmedCount = group.getEntries();
                    confirmed = group.getAmount();
                }
                case DEPOSIT_SUBMITTED -> {
                    pendingCount = group.getEntries();
                    pending = group.getAmount();
                }
                case REFUNDED -> refunded = group.getAmount();
            }
        }
        return new ViewingDepositSummary(confirmedCount, confirmed, pendingCount, pending, refunded);
    }
}
