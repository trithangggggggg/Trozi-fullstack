package ra.demo.service.impl.common;

import lombok.RequiredArgsConstructor;

import ra.demo.exception.CustomException;

import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.service.common.RoomFinder;
import ra.demo.repository.RentalRequestRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.dto.response.RoomResponse;
import ra.demo.model.entity.Amenity;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.RoomImage;
import ra.demo.model.enums.EkycStatus;
import ra.demo.model.enums.RoomStatus;
import ra.demo.repository.ReviewRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.service.common.CommonRoomService;
import ra.demo.service.common.ContactAccessService;
import ra.demo.util.ContactLeakageFilter;
import ra.demo.util.RoomPrivacy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CommonRoomServiceImpl implements CommonRoomService {

    private final RoomRepository roomRepository;
    private final ReviewRepository reviewRepository;
    private final ContactAccessService contactAccess;
    private final ra.demo.service.common.OwnerActivityService activity;
    private final RoomFinder finder;
    private final RentalRequestRepository requests;

    @Override
    public RoomResponse getRoomDetails(Long id) {
        Room room = roomRepository.findById(id)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy thông tin phòng trọ"));

        if (room.getStatus() == RoomStatus.INACTIVE) {
            throw CustomException.notFound("Phòng trọ này đã ngừng hoạt động hoặc đã bị xóa");
        }
        if ((room.getStatus() == RoomStatus.DRAFT || Boolean.TRUE.equals(room.getHiddenByAdmin())
                || room.getLandlord().getStatus() != ra.demo.model.enums.UserStatus.ACTIVE)
                && !contactAccess.canViewRoom(room)) {
            throw CustomException.notFound("Tin phòng này chưa được công khai.");
        }

        var dto = mapToRoomResponse(room);
        dto.setOnHold((room.getStatus()==RoomStatus.DISPLAYING || room.getStatus()==RoomStatus.TEMPORARILY_HIDDEN)
                && !Boolean.TRUE.equals(room.getHiddenByAdmin())
                && !requests.heldRoomIds(List.of(id),java.time.Instant.now()).isEmpty());
        if (!room.isSampleListing()) dto.setOwnerActivity(activity.summary(room.getLandlord().getId()));
        return dto;
    }

    @Override
    public Page<RoomResponse> searchRooms(RoomCriteria criteria, Pageable pageable) {
        var page = finder.find(criteria, null, java.time.Instant.now(), pageable);
        return page.map(mapper(page.getContent(), true));
    }

    @Override
    public Page<RoomResponse> mapRooms(Page<Room> page) {
        return page.map(mapper(page.getContent(), false));
    }

    @Override
    public List<RoomResponse> mapRooms(List<Room> rooms) {
        return rooms.stream().map(mapper(rooms, false)).toList();
    }

    private record Rating(int count, double average) {
        static final Rating EMPTY = new Rating(0, 0d);
    }

    private Function<Room, RoomResponse> mapper(List<Room> rooms, boolean publicSearch) {
        List<Long> ids = rooms.stream().map(Room::getId).toList();
        Map<Long, Rating> ratings = new HashMap<>();
        if (!ids.isEmpty()) {
            for (Object[] row : reviewRepository.findReviewStatsByRoomIds(ids)) {
                ratings.put((Long) row[0], new Rating(((Number) row[1]).intValue(), ((Number) row[2]).doubleValue()));
            }
        }
        Set<Long> held = publicSearch && !ids.isEmpty() ? requests.heldRoomIds(ids, java.time.Instant.now()) : Set.of();
        Set<Long> unlocked = publicSearch ? Set.of() : contactAccess.unlockedRoomIds(rooms);
        return room -> {
            Rating rating = ratings.getOrDefault(room.getId(), Rating.EMPTY);
            var dto = mapRoom(room, unlocked.contains(room.getId()), rating.count(), rating.average());
            if (publicSearch) dto.setOnHold(held.contains(room.getId()));
            return dto;
        };
    }

    @Override
    public RoomResponse mapToRoomResponse(Room room) {
        return mapper(List.of(room), false).apply(room);
    }

    private RoomResponse mapRoom(Room room, boolean unlocked, int count, double avg) {

        List<Amenity> amenitiesList = new ArrayList<>(room.getAmenities());
        List<RoomImage> imagesList = new ArrayList<>(room.getImages());

        return RoomResponse.builder()
                .id(room.getId())
                .sampleListing(room.isSampleListing())
                .landlordId(room.getLandlord().getId())
                .landlordName(ContactLeakageFilter.mask(room.getLandlord().getFullName()))
                .landlordAvatar(room.getLandlord().getAvatar())
                .landlordContactUnlocked(unlocked)
                .landlordPhone(unlocked ? room.getLandlord().getPhoneNumber() : null)
                .landlordVerified(room.getLandlord().getEkycStatus() == EkycStatus.VERIFIED)
                .landlordReputationScore(room.getLandlord().getReputationScore())
                .roomName(unlocked ? room.getRoomName() : RoomPrivacy.publicText(room.getRoomName(), room.getAddress()))
                .address(unlocked ? room.getAddress() : RoomPrivacy.approximateAddress(room.getAddress()))
                .latitude(room.getLatitude())
                .longitude(room.getLongitude())
                .area(room.getArea())
                .price(room.getPrice())
                .description(unlocked ? room.getDescription() : RoomPrivacy.publicText(room.getDescription(), room.getAddress()))
                .roomType(room.getRoomType() != null ? room.getRoomType().name() : null)
                .maxCapacity(room.getMaxCapacity())
                .floorNumber(room.getFloorNumber())
                .roomNumber(unlocked ? room.getRoomNumber() : null)
                .depositAmount(room.getDepositAmount())
                .electricityPrice(room.getElectricityPrice())
                .waterPrice(room.getWaterPrice())
                .internetPrice(room.getInternetPrice())
                .cleaningFee(room.getCleaningFee())
                .parkingFee(room.getParkingFee())
                .status(room.getStatus())
                .hiddenByAdmin(Boolean.TRUE.equals(room.getHiddenByAdmin()))
                .amenities(amenitiesList)
                .images(imagesList)
                .ratingAverage(avg)
                .ratingCount(count)
                .availabilityConfirmedAt(room.getAvailabilityConfirmedAt())
                .createdAt(room.getCreatedAt())
                .build();
    }
}
