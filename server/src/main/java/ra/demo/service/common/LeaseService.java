package ra.demo.service.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import java.time.*;
import java.util.*;

import static ra.demo.model.entity.LeaseEvent.Kind.*;
import static ra.demo.model.entity.LeaseEvent.State.*;
import static ra.demo.service.common.PaymentTerms.ZONE;

@Service
@RequiredArgsConstructor
@Transactional
public class LeaseService {
    private final ContractRepository contracts;
    private final InvoiceRepository invoices;
    private final LeaseEventRepository events;
    private final RoomRepository rooms;
    private final NotificationService notifications;
    private final AuditLogService audit;

    public record Proposal(LeaseEvent.Kind kind, LocalDate effectiveDate, String notes, String inventory,
                           Integer keyCount, Double electricity, Double water, List<String> photos) {}
    public record Decision(LeaseEvent.State state, String response) {}
    public record Entry(Long id, LeaseEvent.Kind kind, LeaseEvent.State state, boolean byOwner, Instant createdAt,
                        LocalDate effectiveDate, LocalDate previousEnd, String notes, String inventory,
                        Integer keyCount, Double electricity, Double water, int photoCount,
                        Instant decidedAt, String response) {}
    public record History(LocalDate today, List<Entry> entries, double unpaid, double pending,
                          Double electricity, Double water, boolean firstSettled) {}

    private Contract load(Long id, User actor, boolean write) {
        var c = (write ? contracts.findLockedById(id) : contracts.findById(id))
                .orElseThrow(() -> new CustomException("Không tìm thấy hợp đồng.",404));
        if (!actor.getId().equals(c.getTenant().getId()) && !actor.getId().equals(c.getLandlord().getId())
                && (write || actor.getRole() != UserRole.ADMIN))
            throw new CustomException("Bạn không tham gia hợp đồng này.",403);
        return c;
    }

    private Entry view(LeaseEvent e) {
        return new Entry(e.getId(), e.getKind(), e.getState(), e.getAuthorId().equals(e.getContract().getLandlord().getId()),
                e.getCreatedAt(), e.getEffectiveDate(), e.getPreviousEnd(), e.getNotes(), e.getInventory(),
                e.getKeyCount(), e.getElectricity(), e.getWater(), e.getPhotoCount(), e.getDecidedAt(), e.getResponse());
    }

    @Transactional(readOnly=true)
    public History history(Long id, User actor) {
        var c = load(id, actor, false);
        var entries = events.findByContractIdOrderByIdDesc(id);
        double unpaid = 0, pending = 0;
        for (Invoice bill : c.getInvoices()) {
            if ("PLATFORM".equals(bill.getPaymentRecipient())) continue;
            if (bill.getStatus() == InvoiceStatus.UNPAID || bill.getStatus() == InvoiceStatus.OVERDUE)
                unpaid += bill.getTotalAmount();
            if (bill.getStatus() == InvoiceStatus.PENDING_CONFIRM) pending += bill.getTotalAmount();
        }
        var last = lastReading(c, entries);
        return new History(LocalDate.now(ZONE), entries.stream().map(this::view).toList(), unpaid, pending,
                last == null ? null : last.electricityEnd(), last == null ? null : last.waterEnd(), firstSettled(c));
    }

    @Transactional(readOnly=true)
    public List<String> photos(Long id, Long eventId, User actor) {
        load(id,actor,false);
        var e = events.findById(eventId).filter(row -> row.getContract().getId().equals(id))
                .orElseThrow(() -> new CustomException("Không tìm thấy biên bản.",404));
        return List.copyOf(e.getPhotos());
    }

    private MeterReadings lastReading(Contract c, List<LeaseEvent> entries) {
        return c.getInvoices().stream().filter(i -> i.getStatus() != InvoiceStatus.CANCELLED && i.getReadings() != null)
                .max(Comparator.comparing(Invoice::getYear).thenComparing(Invoice::getMonth))
                .map(Invoice::getReadings).orElseGet(() -> entries.stream()
                        .filter(e -> e.getKind() == MOVE_IN && e.getState() == ACCEPTED)
                        .map(e -> new MeterReadings(null,e.getElectricity(),null,e.getWater())).findFirst().orElse(null));
    }

    private boolean firstSettled(Contract c) {
        return c.getInvoices().stream().filter(i -> "PLATFORM".equals(i.getPaymentRecipient()))
                .allMatch(i -> i.getStatus() == InvoiceStatus.PAID && i.getPayoutStatus() != null
                        && i.getPayoutStatus().paidToLandlord());
    }

    private static String clean(String s, int max) {
        var text = Objects.toString(s,"").strip();
        if (text.length() > max) throw new CustomException("Nội dung vượt quá " + max + " ký tự.",400);
        return text;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new CustomException(message,409);
    }

    private void validate(Contract c, LeaseEvent e, List<LeaseEvent> entries, boolean accepting) {
        var today = LocalDate.now(ZONE);
        var date = e.getEffectiveDate();
        boolean active = c.getStatus() == ContractStatus.ACTIVE && !today.isAfter(c.getEndDate());
        require(c.getReturnedOn() == null && (c.getStatus() == ContractStatus.ACTIVE || c.getStatus() == ContractStatus.EXPIRED),
                "Hợp đồng không còn ở giai đoạn thuê phòng.");
        require(c.getDepositCustodyStatus() == null || c.getDepositCustodyStatus() == DepositCustodyStatus.NOT_HELD ||
                c.getDepositCustodyStatus() == DepositCustodyStatus.HELD_BY_PLATFORM ||
                (e.getKind()==MOVE_OUT && c.getDepositCustodyStatus().isHeld()),
                "Tiền cọc đang được xử lý hoặc đã tất toán.");
        require(c.getEndDate().equals(e.getPreviousEnd()), "Thời hạn hợp đồng đã thay đổi.");
        require(!date.isBefore(c.getStartDate()), "Ngày đề xuất sớm hơn ngày bắt đầu hợp đồng.");
        switch (e.getKind()) {
            case RENEW -> {
                require(active && date.isAfter(c.getEndDate()) && date.getYear() <= 2100,
                        "Ngày gia hạn phải sau ngày kết thúc và hợp đồng phải còn hiệu lực.");
                require(c.getAgreedMoveOut() == null, "Hai bên đã thống nhất lịch trả phòng.");
            }
            case CANCEL_NOTICE -> require(date.equals(c.getAgreedMoveOut()), "Lịch hẹn đã thay đổi hoặc đã được hủy.");
            case NOTICE -> require(!date.isBefore(today) && date.getYear() <= 2100 &&
                    (!active || !date.isAfter(c.getEndDate())), "Chọn ngày từ hôm nay đến khi hết hạn. Hãy gia hạn nếu cần ở thêm.");
            case MOVE_IN, MOVE_OUT -> {
                require(!date.isAfter(today), "Chỉ lập biên bản cho ngày đã bàn giao.");
                if (e.getNotes().isBlank() || e.getInventory().isBlank() || e.getKeyCount() == null ||
                        e.getKeyCount() < 0 || e.getKeyCount() > 100)
                    throw new CustomException("Ghi tình trạng phòng, tài sản và số chìa khóa (0–100).",400);
                new MeterReadings(0d,e.getElectricity(),0d,e.getWater()).validate();
                if (e.getKind() == MOVE_IN) {
                    require(active && entries.stream().noneMatch(r -> r.getKind()==MOVE_IN && r.getState()==ACCEPTED),
                            "Không thể lập thêm biên bản nhận phòng.");
                    var handover = MeterTimeline.Handover.from(e);
                    for (var bill : c.getInvoices()) {
                        if (bill.getStatus() != InvoiceStatus.CANCELLED && bill.getReadings() != null)
                            handover.check(BillingPeriod.startOf(bill), bill.getReadings());
                    }
                } else {
                    require(firstSettled(c), "Hãy đối soát xong hóa đơn kỳ đầu trước khi trả phòng.");
                    for (var bill : c.getInvoices()) {
                        if (bill.getStatus() == InvoiceStatus.CANCELLED || !BillingPeriod.startOf(bill).isAfter(date)) continue;
                        String action = switch (bill.getStatus()) {
                            case UNPAID, OVERDUE -> "Hãy sửa hoặc xóa hóa đơn trước khi trả phòng.";
                            default -> "Hãy đối soát khoản đã chuyển và ngày trả phòng trước khi xác nhận.";
                        };
                        throw new CustomException("Hóa đơn " + bill.getMonth() + "/" + bill.getYear()
                                + " bắt đầu sau ngày trả phòng. " + action, 409);
                    }
                    var last = lastReading(c, entries);
                    require(last == null || (e.getElectricity() >= last.electricityEnd() && e.getWater() >= last.waterEnd()),
                            "Chỉ số trả phòng thấp hơn mốc đã ghi nhận.");
                    require(entries.stream().noneMatch(r -> r.getKind()==MOVE_IN && r.getState()==ACCEPTED &&
                            (r.getEffectiveDate().isAfter(date) || r.getElectricity() > e.getElectricity() || r.getWater() > e.getWater())),
                            "Ngày và chỉ số trả phòng không được thấp hơn lúc nhận phòng.");
                    if (accepting) require(c.getInvoices().stream().noneMatch(i ->
                            i.getStatus()==InvoiceStatus.PENDING_CONFIRM), "Cần đối soát các khoản đã báo chuyển trước.");
                }
            }
        }
    }

    public Entry propose(Long id, User actor, Proposal body) {
        var c = load(id,actor,true);
        if (body.kind()==null || body.effectiveDate()==null)
            throw new CustomException("Chọn nghiệp vụ và ngày thực hiện.",400);
        boolean owner = actor.getId().equals(c.getLandlord().getId());
        boolean report = body.kind()==MOVE_IN || body.kind()==MOVE_OUT;
        if (report && !owner) throw new CustomException("Chủ trọ lập biên bản để người thuê xác nhận.",403);
        var entries = events.findByContractIdOrderByIdDesc(id);
        require(entries.stream().noneMatch(r -> r.getState()==PENDING), "Hãy xử lý đề xuất đang chờ trước.");
        var event = new LeaseEvent();
        event.setContract(c);
        event.setKind(body.kind());
        event.setAuthorId(actor.getId());
        event.setPreviousEnd(c.getEndDate());
        event.setEffectiveDate(body.effectiveDate());
        event.setNotes(clean(body.notes(),1500));
        if (report) {
            event.setInventory(clean(body.inventory(),1000));
            event.setKeyCount(body.keyCount());
            event.setElectricity(body.electricity());
            event.setWater(body.water());
        }
        validate(c,event,entries,false);
        if (report && body.photos()!=null) {
            if (body.photos().size()>4 || body.photos().stream().anyMatch(Objects::isNull)
                    || body.photos().stream().mapToLong(String::length).sum()>5_000_000)
                throw new CustomException("Tối đa 4 ảnh, tổng dung lượng sau nén dưới 3,7 MB.",400);
            for (var photo : body.photos()) {
                try { event.getPhotos().add(ContractDocument.cleanPage(photo)); }
                catch (CustomException error) { throw new CustomException("Ảnh bàn giao không hợp lệ. Hãy chọn lại ảnh JPEG.",400); }
            }
        }
        event.setPhotoCount(event.getPhotos().size());
        events.save(event);
        c.setPendingLeaseAction(event.getKind().name());
        notifyOther(c,owner,"Đề xuất " + label(event.getKind()),event.getEffectiveDate().toString());
        audit.record(actor.getEmail(),"LEASE_"+event.getKind(),"Contract",id,"Đề xuất #" + event.getId());
        return view(event);
    }

    public Entry decide(Long id, Long eventId, User actor, Decision decision) {
        var c = load(id,actor,true);
        var entries = events.findByContractIdOrderByIdDesc(id);
        var event = entries.stream().filter(e -> e.getId().equals(eventId)).findFirst()
                .orElseThrow(() -> new CustomException("Không tìm thấy đề xuất.",404));
        require(event.getState()==PENDING, "Đề xuất đã được xử lý.");
        if (decision.state()==null || decision.state()==PENDING) throw new CustomException("Chọn cách xử lý.",400);
        if (actor.getId().equals(event.getAuthorId()) != (decision.state()==WITHDRAWN))
            throw new CustomException("Chỉ người gửi được rút đề xuất. Bên còn lại xác nhận hoặc từ chối.",403);
        var response = clean(decision.response(),500);
        if (decision.state()==REJECTED && response.isBlank()) throw new CustomException("Hãy ghi lý do từ chối.",400);
        if (decision.state()==ACCEPTED) {
            validate(c,event,entries,true);
            switch(event.getKind()) {
                case RENEW -> {
                    var oldEnd = c.getEndDate();
                    if (c.getOriginalEndDate()==null) c.setOriginalEndDate(c.getEndDate());
                    c.setEndDate(event.getEffectiveDate());
                    // Only editable direct bills change. Signed payment evidence keeps its original dates.
                    for (var bill : invoices.editableEndingOn(id, oldEnd)) {
                        var covered = BillingPeriod.coverageEnd(bill);
                        if (covered.isAfter(oldEnd)) new BillingPeriod(BillingPeriod.startOf(bill), covered).applyTo(bill);
                    }
                }
                case CANCEL_NOTICE -> c.setAgreedMoveOut(null);
                case NOTICE -> c.setAgreedMoveOut(event.getEffectiveDate());
                case MOVE_OUT -> {
                    c.setReturnedOn(event.getEffectiveDate());
                    c.setStatus(ContractStatus.TERMINATED);
                    var room = rooms.findForMediaUpdate(c.getRoom().getId()).orElseThrow();
                    if (room.getStatus()==RoomStatus.RENTED &&
                            contracts.findByRoomIdAndStatus(room.getId(),ContractStatus.ACTIVE).isEmpty()) {
                        room.setStatus(RoomStatus.TEMPORARILY_HIDDEN);
                    }
                }
                case MOVE_IN -> { /* Handover records never trigger escrow disbursement. */ }
            }
        }
        event.setState(decision.state());
        event.setDecidedBy(actor.getId());
        event.setDecidedAt(Instant.now());
        event.setResponse(response);
        c.setPendingLeaseAction(null);
        String title = switch(decision.state()) {
            case ACCEPTED -> "Đã xác nhận ";
            case WITHDRAWN -> "Đã rút ";
            default -> "Đã từ chối ";
        };
        notifyOther(c,actor.getId().equals(c.getLandlord().getId()),title+label(event.getKind()),response);
        audit.record(actor.getEmail(),"LEASE_"+event.getKind()+"_"+decision.state(),"Contract",id,"Đề xuất #"+eventId);
        return view(event);
    }

    private String label(LeaseEvent.Kind kind) {
        return switch (kind) {
            case RENEW -> "gia hạn hợp đồng";
            case NOTICE -> "lịch trả phòng";
            case CANCEL_NOTICE -> "hủy lịch trả phòng";
            case MOVE_IN -> "biên bản nhận phòng";
            case MOVE_OUT -> "biên bản trả phòng";
        };
    }

    private void notifyOther(Contract c, boolean owner, String title, String details) {
        notifications.sendNotification(owner ? c.getTenant() : c.getLandlord(), title+" #"+c.getId(),
                c.getRoom().getRoomName()+" · "+details, owner ? "/tenant/contracts" : "/landlord/contracts");
    }
}
