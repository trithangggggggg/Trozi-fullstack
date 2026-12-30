package ra.demo.service.common;

import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.entity.BookingEvent.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.util.RoomPrivacy;

@Service
@RequiredArgsConstructor
public class BookingHistory {
    private final BookingEventRepository events;
    private final RentalRequestRepository requests;

    public record Entry(Long id, Kind kind, Actor actor, Instant occurredAt, RequestStatus status,
                        HoldStage holdStage, Instant viewingAt, Instant stageDeadline, String reason) {}
    public record Timeline(boolean complete, List<Entry> entries) {}

    @Transactional(readOnly=true)
    public Timeline get(Long id, User viewer) {
        var request = requests.findById(id).orElseThrow(BookingHistory::missing);
        if (viewer.getRole() != UserRole.ADMIN
                && !(viewer.getRole() == UserRole.TENANT && request.getTenant().getId().equals(viewer.getId()))
                && !(viewer.getRole() == UserRole.LANDLORD && request.getRoom().getLandlord().getId().equals(viewer.getId())))
            throw missing();
        var entries = events.findByRequestIdOrderByIdDesc(id).stream()
                .map(e -> new Entry(e.getId(),e.getKind(),e.getActor(),e.getOccurredAt(),e.getStatus(),
                        e.getHoldStage(),e.getViewingAt(),e.getStageDeadline(),e.getReason())).toList();
        boolean complete = !entries.isEmpty() && (entries.getLast().kind() == Kind.VIEWING_REQUESTED
                || entries.getLast().kind() == Kind.HOLD_REQUESTED);
        return new Timeline(complete, entries);
    }

    private static CustomException missing() {
        return new CustomException("Không tìm thấy lịch hẹn.",404);
    }

    public static String reason(RentalRequest request, String input, String fallback) {
        if (input == null || input.isBlank()) return fallback;
        String clean = RoomPrivacy.publicText(input.strip(), java.util.Objects.toString(request.getRoom().getAddress(),""));
        if (input.strip().length() > 240 || clean.length() > 255)
            throw new CustomException("Lý do tối đa 240 ký tự.",400);
        return clean;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void add(RentalRequest request, Kind kind, Actor actor) {
        // Only publish reasons for decisions. A later refund must not rewrite an earlier cancellation.
        String reason = switch (kind) {
            case REJECTED, CANCELLED, OWNER_CANCELLED, APPROVAL_EXPIRED, PAYMENT_EXPIRED,
                    TRANSFER_MISSING, ROOM_TAKEN, REFUNDED -> request.getRejectReason();
            default -> null;
        };
        events.save(new BookingEvent(request,kind,actor,reason));
    }
}
