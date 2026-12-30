package ra.demo.service.common;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;

@Service
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class BookingGuard {
    private final RoomRepository rooms;
    private final RentalRequestRepository requests;

    // Acquire the room before its request. Different request IDs can compete for the same room.
    public RentalRequest lock(Long id) {
        var roomId = requests.roomIdFor(id).orElseThrow(BookingGuard::missing);
        rooms.findForMediaUpdate(roomId).orElseThrow(BookingGuard::missing);
        return requests.findLockedById(id).orElseThrow(BookingGuard::missing);
    }

    private static CustomException missing() {
        return new CustomException("Không tìm thấy yêu cầu thuê phòng.",404);
    }

    public void requireAvailable(RentalRequest request) {
        var room = request.getRoom();
        if (room.isSampleListing() || room.getStatus() != RoomStatus.DISPLAYING
                || Boolean.TRUE.equals(room.getHiddenByAdmin()) || room.getLandlord().getStatus() != UserStatus.ACTIVE)
            throw new CustomException("Phòng không còn khả dụng để giữ chỗ.",409);
        if (requests.hasOtherHold(room.getId(),request.getId(),Instant.now()))
            throw new CustomException("Phòng đang có khách khác giữ chỗ hoặc chờ đối soát.",409);
    }
}
