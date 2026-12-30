package ra.demo.service.impl.landlord;

import java.util.ArrayList;
import java.util.List;
import ra.demo.model.dto.response.LandlordRevenue;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.repository.InvoiceRepository.RevenueGroup;

final class RevenueReport {
    private RevenueReport() {}

    private static class Totals {
        double paid;
        double unpaid;
        double overdue;

        void add(RevenueGroup group) {
            boolean disbursed = !"PLATFORM".equals(group.getRecipient())
                    || (group.getPayout() != null && group.getPayout().paidToLandlord());
            if (group.getState() == InvoiceStatus.PAID && disbursed) paid += group.getAmount();
            else if (group.getState() == InvoiceStatus.OVERDUE) overdue += group.getAmount();
            else unpaid += group.getAmount();
        }
    }

    static LandlordRevenue from(int year, List<RevenueGroup> groups) {
        var periods = new Totals[12];
        for (int index = 0; index < periods.length; index++) periods[index] = new Totals();
        for (var group : groups) periods[group.getPeriod() - 1].add(group);

        var months = new ArrayList<LandlordRevenue.Month>(12);
        double paid = 0, unpaid = 0, overdue = 0;
        for (int m = 1; m <= 12; m++) {
            var row = periods[m - 1];
            paid += row.paid;
            unpaid += row.unpaid;
            overdue += row.overdue;
            months.add(new LandlordRevenue.Month("Tháng " + m, m, row.paid, row.unpaid, row.overdue,
                    row.paid + row.unpaid + row.overdue));
        }
        return new LandlordRevenue(year, paid, unpaid, overdue, paid + unpaid + overdue, List.copyOf(months));
    }
}
