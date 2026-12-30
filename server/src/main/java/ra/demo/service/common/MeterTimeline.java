package ra.demo.service.common;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Invoice;
import ra.demo.model.entity.LeaseEvent;
import ra.demo.model.entity.MeterReadings;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.LeaseEventRepository;

@Service
@RequiredArgsConstructor
public class MeterTimeline {
    private final InvoiceRepository invoices;
    private final LeaseEventRepository events;

    public record Handover(LocalDate date, double electricity, double water) {
        static Handover from(LeaseEvent event) {
            return new Handover(event.getEffectiveDate(), event.getElectricity(), event.getWater());
        }

        public void check(LocalDate start, MeterReadings readings) {
            if (date.equals(start) && (readings.electricityStart() != electricity || readings.waterStart() != water))
                throw new CustomException("Số đầu kỳ phải khớp biên bản nhận phòng cùng ngày.", 409);
            if (readings.electricityStart() < electricity || readings.waterStart() < water)
                throw new CustomException("Số đầu kỳ không được thấp hơn chỉ số nhận phòng.", 409);
        }
    }

    public Map<Long,Handover> handovers(Collection<Long> contracts) {
        if (contracts.isEmpty()) return Map.of();
        var result = new HashMap<Long,Handover>();
        for (var e : events.findByContractIdInAndKindAndState(contracts, LeaseEvent.Kind.MOVE_IN, LeaseEvent.State.ACCEPTED))
            result.put(e.getContract().getId(), Handover.from(e));
        return result;
    }

    private static YearMonth month(Invoice invoice) {
        return YearMonth.of(invoice.getYear(), invoice.getMonth());
    }

    // Adjacent bills share an exact reading. Across a gap only the direction is known.
    public void check(Contract contract, LocalDate start, MeterReadings readings) {
        readings.validate();
        var period = YearMonth.from(start);
        int key = period.getYear() * 12 + period.getMonthValue();
        var moveIn = handovers(List.of(contract.getId())).get(contract.getId());
        if (moveIn != null) moveIn.check(start, readings);
        invoices.previousMeter(contract.getId(), key).ifPresent(previous -> {
            var last = previous.getReadings();
            if (month(previous).plusMonths(1).equals(period) && !readings.follows(last))
                throw new CustomException("Chỉ số đầu kỳ phải trùng số cuối kỳ trước. Hãy tải lại bảng.", 409);
            if (readings.electricityStart() < last.electricityEnd() || readings.waterStart() < last.waterEnd())
                throw new CustomException("Số đầu kỳ thấp hơn mốc đã chốt tháng " + previous.getMonth() + "/" + previous.getYear() + ".", 409);
        });
        invoices.nextMeter(contract.getId(), key).ifPresent(next -> {
            var after = next.getReadings();
            if (month(next).minusMonths(1).equals(period) && !after.follows(readings))
                throw new CustomException("Chỉ số cuối kỳ phải trùng số đầu kỳ sau đã chốt.", 409);
            if (readings.electricityEnd() > after.electricityStart() || readings.waterEnd() > after.waterStart())
                throw new CustomException("Số cuối kỳ vượt mốc đã chốt tháng " + next.getMonth() + "/" + next.getYear() + ".", 409);
        });
    }
}
