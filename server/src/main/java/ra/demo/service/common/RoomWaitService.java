package ra.demo.service.common;

import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;
import ra.demo.util.RoomPrivacy;

@Service
@RequiredArgsConstructor
@Transactional
public class RoomWaitService {
    private final RoomWaitRepository waits;
    private final RoomRepository rooms;
    private final RentalRequestRepository requests;
    private final UserRepository users;
    private final NotificationService notifications;

    public record Ticket(Long roomId, String roomName, long position, Instant joinedAt, Instant notifiedAt) {}

    private boolean visible(Room room) {
        return !room.isSampleListing() && !Boolean.TRUE.equals(room.getHiddenByAdmin())
                && room.getLandlord().getStatus()==UserStatus.ACTIVE
                && (room.getStatus()==RoomStatus.DISPLAYING || room.getStatus()==RoomStatus.TEMPORARILY_HIDDEN);
    }

    private Ticket view(RoomWait w) {
        long place = w.getNotifiedAt() != null ? 0 :
                1 + waits.countByRoomIdAndNotifiedAtIsNullAndIdLessThan(w.getRoom().getId(), w.getId());
        return view(w, place);
    }

    private Ticket view(RoomWait w, long place) {
        var room = w.getRoom();
        String name = visible(room) ? RoomPrivacy.publicText(room.getRoomName(),room.getAddress()) : "Tin không còn công khai";
        return new Ticket(room.getId(), name, place, w.getJoinedAt(), w.getNotifiedAt());
    }

    @Transactional(readOnly=true)
    public List<Ticket> mine(Long tenantId) {
        var tickets = waits.findByTenantIdOrderByIdDesc(tenantId);
        var positions = new HashMap<Long,Long>();
        if (tickets.stream().anyMatch(t -> t.getNotifiedAt() == null))
            for (var row : waits.positions(tenantId)) positions.put(row.getTicketId(), row.getPlace());
        return tickets.stream().map(t -> view(t, positions.getOrDefault(t.getId(), 0L))).toList();
    }

    private Room lock(Long id) {
        return rooms.findForMediaUpdate(id).orElseThrow(() -> new CustomException("Không tìm thấy phòng.",404));
    }

    public Ticket join(Long tenantId, Long roomId) {
        var tenant = users.findLockedById(tenantId).orElseThrow();
        var room = lock(roomId);
        if (tenant.getRole()!=UserRole.TENANT || tenant.getStatus()!=UserStatus.ACTIVE ||
                tenantId.equals(room.getLandlord().getId()))
            throw new CustomException("Chỉ người thuê được tham gia danh sách chờ.",403);
        if (!visible(room)) throw new CustomException("Tin này không nhận danh sách chờ.",409);
        var existing = waits.findByTenantIdAndRoomId(tenantId,roomId);
        if (existing.isPresent()) return view(existing.get());
        var holds = requests.holdingTenantIds(room.getId(), Instant.now());
        if (holds.isEmpty()) throw new CustomException("Lượt giữ đã kết thúc. Vui lòng kiểm tra lại phòng.",409);
        if (holds.contains(tenantId))
            throw new CustomException("Bạn đang giữ phòng này. Xem tiến độ trong Lịch hẹn.",409);
        if (waits.countByTenantId(tenantId)>=20) throw new CustomException("Bạn đang chờ tối đa 20 phòng.",409);
        var ticket = new RoomWait();
        ticket.setTenant(tenant);
        ticket.setRoom(room);
        return view(waits.save(ticket));
    }

    public void leave(Long tenantId, Long roomId) {
        lock(roomId);
        waits.findByTenantIdAndRoomId(tenantId,roomId).ifPresent(waits::delete);
    }

    // Notification order only. A ticket never grants the right to pay a deposit.
    public void advance(Long roomId, Instant now) {
        var room = rooms.findForMediaUpdate(roomId).orElse(null);
        if (room==null) return;
        var queue = waits.findByRoomIdOrderById(roomId);
        if (queue.isEmpty()) return;
        if (!visible(room)) {
            waits.deleteAll(queue);
            return;
        }
        var holds = requests.holdingTenantIds(room.getId(), now);
        if (room.getStatus()!=RoomStatus.DISPLAYING && holds.isEmpty()) {
            waits.deleteAll(queue);
            return;
        }
        boolean canNotify = room.getStatus()==RoomStatus.DISPLAYING && holds.isEmpty();
        for (var w : queue) {
            var tenant = w.getTenant();
            if (tenant.getStatus()!=UserStatus.ACTIVE || tenant.getRole()!=UserRole.TENANT
                    || holds.contains(tenant.getId())
                    || w.getJoinedAt().plus(Duration.ofDays(30)).isBefore(now)) {
                waits.delete(w);
            } else if (w.getNotifiedAt()!=null) {
                if (!holds.isEmpty() || !now.isBefore(w.getNotifiedAt().plus(Duration.ofMinutes(15)))) waits.delete(w);
                else canNotify = false;
            } else if (canNotify) {
                w.setNotifiedAt(now);
                notifications.sendNotification(tenant,"Phòng trong danh sách chờ đã mở lại",
                        RoomPrivacy.publicText(room.getRoomName(),room.getAddress()) +
                        " đã hết lượt giữ. Kiểm tra tình trạng hiện tại trước khi gửi yêu cầu.", "/rooms/"+roomId);
                canNotify = false;
            }
        }
    }

    public void confirmAvailable(Long ownerId,Long roomId) {
        var room = lock(roomId);
        if (!room.getLandlord().getId().equals(ownerId)) throw new CustomException("Bạn không quản lý phòng này.",403);
        if (!visible(room) || room.getStatus()!=RoomStatus.DISPLAYING ||
                !requests.heldRoomIds(List.of(roomId),Instant.now()).isEmpty())
            throw new CustomException("Phòng đang được giữ hoặc không công khai.",409);
        room.setAvailabilityConfirmedAt(LocalDateTime.now());
    }
}
