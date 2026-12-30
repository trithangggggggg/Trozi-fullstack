package ra.demo.service.common;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.enums.ContractStatus;
import ra.demo.model.enums.RequestStatus;
import ra.demo.model.enums.UserRole;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.util.SecurityUtils;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ContactAccessService {
    private static final List<RequestStatus> APPROVED = List.of(RequestStatus.ACCEPTED, RequestStatus.DEPOSIT_SUBMITTED);
    private static final List<RequestStatus> PAID = List.of(RequestStatus.DEPOSIT_CONFIRMED, RequestStatus.DISBURSED);
    private final RentalRequestRepository requests;
    private final ContractRepository contracts;

    public boolean canViewRoom(Room room) {
        User viewer = SecurityUtils.currentUserOrNull();
        if (viewer == null) return false;
        if (viewer.getRole() == UserRole.ADMIN || viewer.getId().equals(room.getLandlord().getId())) return true;
        return viewer.getRole() == UserRole.TENANT &&
                (requests.existsByTenantIdAndRoomIdAndStatusIn(viewer.getId(), room.getId(), PAID)
                || requests.existsByTenantIdAndRoomIdAndHoldStageIsNotNullAndStatusIn(viewer.getId(), room.getId(), APPROVED)
                || contracts.existsByTenantIdAndRoomIdAndStatus(viewer.getId(), room.getId(), ContractStatus.ACTIVE));
    }

    public Set<Long> unlockedConversationIds(List<Long> ids) {
        return ids.isEmpty() ? Set.of() : requests.unlockedConversationIds(ids, PAID, APPROVED);
    }

    public Set<Long> unlockedRoomIds(List<Room> rooms) {
        User viewer = SecurityUtils.currentUserOrNull();
        if (viewer == null || rooms.isEmpty()) return Set.of();
        if (viewer.getRole() == UserRole.TENANT) {
            return requests.unlockedRoomIds(viewer.getId(), rooms.stream().map(Room::getId).toList(), PAID, APPROVED);
        }
        return rooms.stream()
                .filter(room -> viewer.getRole() == UserRole.ADMIN || viewer.getId().equals(room.getLandlord().getId()))
                .map(Room::getId).collect(Collectors.toSet());
    }

    public boolean canShareInChat(Long tenantId, Long landlordId) {
        return requests.existsByTenantIdAndRoomLandlordIdAndStatusIn(tenantId, landlordId, PAID)
                || requests.existsByTenantIdAndRoomLandlordIdAndHoldStageIsNotNullAndStatusIn(tenantId, landlordId, APPROVED)
                || contracts.existsByTenantIdAndLandlordIdAndStatus(tenantId, landlordId, ContractStatus.ACTIVE);
    }
}
