package ra.demo.model.dto.response;

import java.util.List;

public record LandlordRevenue(int year, double totalPaidYear, double totalPendingYear,
                              double totalOverdueYear, double totalRevenueYear, List<Month> monthlyBreakdown) {
    public record Month(String month, int monthNumber, double paid, double unpaid, double overdue, double total) {}
}
