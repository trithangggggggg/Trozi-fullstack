package ra.demo.service.impl.admin;

import java.io.IOException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Invoice;
import ra.demo.model.enums.ContractStatus;
import ra.demo.model.enums.DepositCustodyStatus;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.model.enums.PayoutStatus;
import ra.demo.model.enums.RequestStatus;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.service.admin.AdminRevenueService;
import ra.demo.service.admin.ViewingDepositSummary;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.InvoiceMapper;
import ra.demo.service.common.PaymentTerms;

@Service
@RequiredArgsConstructor
public class AdminRevenueServiceImpl implements AdminRevenueService {

    private final RentalRequestRepository rentalRequestRepository;
    private final ContractRepository contractRepository;

    @Value("${admin.viewing-deposit:50000}")
    private double viewingDeposit;

    private final InvoiceRepository invoices;
    private final InvoiceMapper mapper;
    private final IdentityService identities;
    @Value("${app.platform.commission-rate:0.06}") private double comparisonRate;

    private static LocalDate startOfYear(Integer year) {
        int target = year == null ? LocalDate.now(PaymentTerms.ZONE).getYear() : year;
        if (target < 1 || target > 9999) throw CustomException.invalid("Năm báo cáo không hợp lệ.");
        return LocalDate.of(target, 1, 1);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getWalletSummary() {
        var first = invoices.platformFirstInvoices();
        var result = settlement(first);
        var blocked = identities.blockedRecipients(first.stream().map(i -> i.getContract().getLandlord()).toList());
        result.put("firstInvoices", first.stream().map(i -> {
            var response = mapper.map(i);
            if (blocked.contains(i.getContract().getLandlord().getId())) response.blockRecipient();
            return response;
        }).toList());
        var deposits = ViewingDepositSummary.read(rentalRequestRepository, viewingDeposit);
        result.put("confirmedCount", deposits.confirmedCount());
        result.put("pendingCount", deposits.pendingCount());
        result.put("holdingDepositAmount", deposits.confirmedAmount());
        result.put("pendingDepositAmount", deposits.pendingAmount());
        result.put("refundedDepositAmount", deposits.refundedAmount());

        // Thống kê tiền cọc hợp đồng Sàn đang giữ hộ đến khi thanh lý
        var allContracts = contractRepository.contractsWithCustody();
        double heldContractDeposits = 0, pendingReleaseDeposits = 0, releasedContractDeposits = 0;
        List<Map<String, Object>> heldDepositRows = new ArrayList<>();
        for (var c : allContracts) {
            var cs = c.getDepositCustodyStatus();

            double held = c.getHeldDepositAmount() == null ? 0.0 : c.getHeldDepositAmount();
            if (cs.isHeld()) heldContractDeposits += held;
            if (cs == DepositCustodyStatus.READY_TO_RELEASE
                    || cs == DepositCustodyStatus.DISPUTED) {
                pendingReleaseDeposits += held;
            }
            if (cs == DepositCustodyStatus.RELEASED) {
                releasedContractDeposits += held;
            }
            var row = new LinkedHashMap<String, Object>();
            row.put("contractId", c.getId());
            row.put("roomName", c.getRoom() != null ? c.getRoom().getRoomName() : "—");
            row.put("tenantName", c.getTenant() != null ? c.getTenant().getFullName() : "—");
            row.put("tenantPhone", c.getTenant() != null ? c.getTenant().getPhoneNumber() : "");
            row.put("tenantBankName", c.getTenant() != null ? c.getTenant().getBankName() : null);
            row.put("tenantBankAccount", c.getTenant() != null ? c.getTenant().getBankAccountNumber() : null);
            row.put("tenantBankAccountName", c.getTenant() != null ? c.getTenant().getBankAccountName() : null);
            row.put("landlordName", c.getLandlord() != null ? c.getLandlord().getFullName() : "—");
            row.put("landlordBankName", c.getLandlord() != null ? c.getLandlord().getBankName() : null);
            row.put("landlordBankAccount", c.getLandlord() != null ? c.getLandlord().getBankAccountNumber() : null);
            row.put("landlordBankAccountName", c.getLandlord() != null ? c.getLandlord().getBankAccountName() : null);
            row.put("heldDepositAmount", held);
            row.put("depositCustodyStatus", cs.name());
            row.put("settlementDeductionAmount", c.getSettlementDeductionAmount() == null ? 0.0 : c.getSettlementDeductionAmount());
            row.put("settlementRefundAmount", c.getSettlementRefundAmount() == null ? 0.0 : c.getSettlementRefundAmount());
            row.put("settlementReason", c.getSettlementReason());
            row.put("settlementReference",c.getSettlementReference());
            row.put("settlementDecisionNote",c.getSettlementDecisionNote());
            row.put("returnedOn",c.getReturnedOn());
            row.put("settlementTenantNote", c.getSettlementTenantNote());
            row.put("startDate", c.getStartDate());
            row.put("endDate", c.getEndDate());
            row.put("contractStatus", c.getStatus() != null ? c.getStatus().name() : "");
            heldDepositRows.add(row);
        }
        result.put("holdingContractDepositAmount", heldContractDeposits);
        result.put("pendingDepositReleaseAmount", pendingReleaseDeposits);
        result.put("releasedContractDepositAmount", releasedContractDeposits);
        result.put("heldDeposits", heldDepositRows);
        return result;
    }

    private Map<String, Object> settlement(List<Invoice> first) {
        var result = new HashMap<String, Object>();
        double realized=0, pending=0, due=0, sent=0, pendingRefund=0, refunded=0, cashback=0, pendingCashback=0;
        for (var invoice : first) {
            if (invoice.getStatus() == InvoiceStatus.PAID) {
                var payout = Objects.requireNonNullElse(invoice.getPayoutStatus(), PayoutStatus.NOT_APPLICABLE);
                double amount = Objects.requireNonNullElse(invoice.getLandlordPayoutAmount(), 0d);
                realized += invoice.getNetPlatformRevenue();
                cashback += invoice.effectiveCashback();
                if (Boolean.TRUE.equals(invoice.getCancelledBeforeStart()) && payout.held())
                    pendingRefund += invoice.grossAmount();
                if (invoice.getRefundAmount() != null) refunded += invoice.getRefundAmount();
                if (payout.held()) due += amount;
                if (payout.paidToLandlord()) sent += amount;
            } else if (invoice.getStatus() != InvoiceStatus.CANCELLED) {
                pending += invoice.getNetPlatformRevenue();
                pendingCashback += invoice.effectiveCashback();
            }
        }
        result.put("realizedCommissionRevenue", realized);
        result.put("tenantCashbackAmount", cashback);
        result.put("pendingTenantCashbackAmount", pendingCashback);
        result.put("grossCommissionAmount", realized + cashback);
        result.put("netPlatformRevenue", realized);
        result.put("pendingCommissionRevenue", pending);
        result.put("pendingLandlordPayoutAmount", due);
        result.put("disbursedLandlordPayoutAmount", sent);
        result.put("pendingFirstInvoiceRefund", pendingRefund);
        result.put("refundedFirstInvoiceAmount", refunded);
        result.put("commissionRate", comparisonRate);
        for (int percent : List.of(5,6,7)) result.put("estimate"+percent,
                first.stream().filter(i -> i.getStatus() != InvoiceStatus.CANCELLED
                        && !Boolean.TRUE.equals(i.getCancelledBeforeStart())
                        && i.getPayoutStatus() != PayoutStatus.REFUNDED)
                        .mapToLong(i -> Math.round(i.getRoomFee()*percent/100)).sum());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Object> getRevenueAnalytics(Integer year) {
        var start = startOfYear(year).atStartOfDay();
        var end = start.plusYears(1);
        var deposits = rentalRequestRepository.monthlyDeposits(start, end, List.of(
                RequestStatus.DEPOSIT_CONFIRMED, RequestStatus.DISBURSED,
                RequestStatus.DEPOSIT_SUBMITTED, RequestStatus.REFUNDED), viewingDeposit);
        var first = invoices.platformFirstInvoicesBetween(start, end);
        var result = AnnualRevenue.summarize(deposits, first);
        result.putAll(settlement(first));
        result.put("year", start.getYear());
        result.put("viewingDeposit", viewingDeposit);

        // Tính GMV (Gross Merchandise Value) từ các hợp đồng đang ACTIVE theo đúng thời hạn hợp đồng
        List<Contract> activeContracts = contractRepository.findByStatus(ContractStatus.ACTIVE);
        double totalMonthlyRent = activeContracts.stream().mapToDouble(c -> c.getMonthlyRent() != null ? c.getMonthlyRent() : 0.0).sum();
        double gmv = activeContracts.stream().mapToDouble(c -> {
            double rent = c.getMonthlyRent() != null ? c.getMonthlyRent() : 0.0;
            double dep = c.getDepositAmount() != null ? c.getDepositAmount() : 0.0;
            long months = 12;
            if (c.getStartDate() != null && c.getEndDate() != null && c.getEndDate().isAfter(c.getStartDate())) {
                months = Math.max(1, ChronoUnit.MONTHS.between(c.getStartDate(), c.getEndDate()));
                if (ChronoUnit.DAYS.between(c.getStartDate().plusMonths(months), c.getEndDate()) >= 15) months++;
            }
            return dep + (rent * months);
        }).sum();

        result.put("activeContractsCount", activeContracts.size());
        result.put("totalMonthlyRentVolume", totalMonthlyRent);
        result.put("gmv", gmv);

        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] exportRevenueToExcel(Integer year) throws IOException {
        var start = startOfYear(year).atStartOfDay();
        var requests = rentalRequestRepository.depositsForExport(start, start.plusYears(1),
                List.of(RequestStatus.DEPOSIT_CONFIRMED, RequestStatus.DEPOSIT_SUBMITTED));
        return DepositWorkbook.write(start.getYear(), requests, viewingDeposit);
    }
}
