package ra.demo.service.impl.landlord;

import java.math.BigDecimal;
import java.math.RoundingMode;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.InvoiceRequest;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Invoice;

/** Same calculation for single bills, edits, previews and batch issuance. */
final class InvoiceCharges {
    private InvoiceCharges() {}

    private static void validateInvoiceAmounts(InvoiceRequest request) {
        if (java.util.stream.Stream.of(request.getElectricityIndex(), request.getWaterIndex(),
                request.getInternetFee(), request.getServiceFee(), request.getDepositFee(), request.getAdditionalFee())
                .anyMatch(v -> v != null && (!Double.isFinite(v) || v < 0))) {
            throw CustomException.invalid("Chỉ số điện nước và các khoản phí phải là số hữu hạn không âm.");
        }
    }

    private static double usageFee(Double usage, double rate) {
        if (usage == null) return 0;
        if (!Double.isFinite(rate) || rate < 0) throw CustomException.invalid("Đơn giá điện nước không hợp lệ.");
        return BigDecimal.valueOf(usage).multiply(BigDecimal.valueOf(rate)).setScale(0, RoundingMode.HALF_UP).doubleValue();
    }

    static void apply(Invoice invoice, InvoiceRequest request) {
        validateInvoiceAmounts(request);
        Contract contract = invoice.getContract();
        Double roomFee = contract.getMonthlyRent() != null ? contract.getMonthlyRent() : 0.0;
        // Signed rates take precedence over current listing prices.
        Double ePrice = contract.getElectricityPrice() != null
                ? contract.getElectricityPrice()
                : (contract.getRoom().getElectricityPrice() != null ? contract.getRoom().getElectricityPrice() : 3500.0);
        Double wPrice = contract.getWaterPrice() != null
                ? contract.getWaterPrice()
                : (contract.getRoom().getWaterPrice() != null ? contract.getRoom().getWaterPrice() : 25000.0);

        var readings = request.getReadings();
        Double electricity = readings == null ? request.getElectricityIndex() : Double.valueOf(readings.electricityUsed());
        Double water = readings == null ? request.getWaterIndex() : Double.valueOf(readings.waterUsed());
        double electricityFee = usageFee(electricity, ePrice);
        double waterFee = usageFee(water, wPrice);

        int headcount = 1 + (contract.getRoommates() != null ? contract.getRoommates().size() : 0);
        Double internetFee = request.getInternetFee() != null ? request.getInternetFee()
                : (contract.getRoom().getInternetPrice() != null ? contract.getRoom().getInternetPrice() : 0.0);
        Double serviceFee = request.getServiceFee() != null ? request.getServiceFee()
                : (contract.getRoom().getCleaningFee() != null ? contract.getRoom().getCleaningFee() * headcount : 0.0);
        Double depositFee = request.getDepositFee() != null ? request.getDepositFee() : 0.0;
        Double additionalFee = request.getAdditionalFee() != null ? request.getAdditionalFee() : 0.0;

        Double totalAmount = roomFee + electricityFee + waterFee + internetFee + serviceFee + depositFee + additionalFee;

        if (!Double.isFinite(totalAmount) || roomFee < 0 || internetFee < 0 || serviceFee < 0) {
            throw CustomException.invalid("Tổng tiền hóa đơn không hợp lệ.");
        }
        invoice.setMonth(request.getMonth());
        invoice.setYear(request.getYear());
        invoice.setReadings(readings);
        invoice.setElectricityIndex(electricity);
        invoice.setWaterIndex(water);
        invoice.setElectricityFee(electricityFee);
        invoice.setWaterFee(waterFee);
        invoice.setInternetFee(internetFee);
        invoice.setServiceFee(serviceFee);
        invoice.setDepositFee(depositFee);
        invoice.setAdditionalFee(additionalFee);
        invoice.setRoomFee(roomFee);
        invoice.setTotalAmount(totalAmount);
    }
}
