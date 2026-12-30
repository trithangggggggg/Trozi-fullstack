package ra.demo.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;
import java.util.stream.Stream;
import ra.demo.exception.CustomException;

@Embeddable
public record MeterReadings(
        @Column(name = "electricity_start") Double electricityStart,
        @Column(name = "electricity_end") Double electricityEnd,
        @Column(name = "water_start") Double waterStart,
        @Column(name = "water_end") Double waterEnd) {

    public void validate() {
        if (Stream.of(electricityStart, electricityEnd, waterStart, waterEnd)
                .anyMatch(v -> v == null || !Double.isFinite(v) || v < 0 || v > 999999999
                        || BigDecimal.valueOf(v).stripTrailingZeros().scale() > 3)) {
            throw new CustomException("Nhập đủ bốn chỉ số từ 0 đến 999999999, tối đa 3 chữ số thập phân.", 400);
        }
        if (electricityEnd < electricityStart || waterEnd < waterStart) {
            throw new CustomException("Chỉ số cuối kỳ phải lớn hơn hoặc bằng chỉ số đầu kỳ.", 400);
        }
    }

    public double electricityUsed() {
        return BigDecimal.valueOf(electricityEnd).subtract(BigDecimal.valueOf(electricityStart)).doubleValue();
    }

    public double waterUsed() {
        return BigDecimal.valueOf(waterEnd).subtract(BigDecimal.valueOf(waterStart)).doubleValue();
    }

    public boolean follows(MeterReadings previous) {
        return electricityStart.equals(previous.electricityEnd) && waterStart.equals(previous.waterEnd);
    }
}
