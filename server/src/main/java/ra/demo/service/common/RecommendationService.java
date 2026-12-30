package ra.demo.service.common;

import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.model.entity.Room;
import ra.demo.model.enums.RoomStatus;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.RentalRequestRepository;
import ra.demo.repository.RoomImageRepository;
import ra.demo.repository.RoomRepository;
import ra.demo.util.RoomPrivacy;

/**
 * Portfolio edition recommendation service.
 * Returns recent available listings ordered by creation date, optionally matching room type or saved filter.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class RecommendationService {
    private static final int MAX_SUGGESTIONS = 3;

    private final RoomRepository rooms;
    private final RoomFinder finder;
    private final SavedSearchService searches;
    private final RoomImageRepository images;
    private final RentalRequestRepository requests;

    public record Photo(String imageUrl, boolean isCover) {}
    public record Suggestion(Long id, String roomName, String address, Double area, Double price,
                             List<Photo> images, List<String> recommendationReasons) {}
    public record Suggestions(List<Suggestion> content, String source) {}

    public Suggestions forTenant(Long tenant, Long searchId) {
        var saved = searches.mine(tenant);
        var selected = searchId == null ? saved.stream().findFirst() :
                Optional.of(saved.stream().filter(v -> v.id().equals(searchId)).findFirst()
                        .orElseThrow(() -> new CustomException("Không tìm thấy bộ lọc.", 404)));
        String source = selected.map(s -> "Theo bộ lọc “" + s.name() + "”")
                .orElse("Phòng mới đăng còn trống");
        RoomCriteria criteria = selected.map(v -> v.filters().openOnly()).orElseGet(RoomCriteria::available);
        return latestMatches(criteria, rooms.roomsInProgress(tenant),
                selected.isPresent() ? List.of("Khớp bộ lọc") : List.of("Phòng mới đăng"), source);
    }

    public Suggestions similar(Long roomId) {
        Room room = rooms.findById(roomId).filter(r -> r.getStatus() == RoomStatus.DISPLAYING
                && !Boolean.TRUE.equals(r.getHiddenByAdmin()) && r.getLandlord().getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new CustomException("Không tìm thấy tin.", 404));
        RoomCriteria criteria = new RoomCriteria(
                null, room.getRoomType(), null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, true);
        return latestMatches(criteria, Set.of(roomId), List.of("Cùng loại phòng"), "Phòng tương tự mới đăng");
    }

    private Suggestions latestMatches(RoomCriteria filters, Set<Long> exclude, List<String> defaultReasons, String source) {
        var now = Instant.now();
        var pageable = PageRequest.of(0, 20, Sort.by("createdAt", "id").descending());
        var candidates = finder.find(filters, null, now, pageable).getContent();

        List<Room> selected = new ArrayList<>();
        Set<Long> selectedIds = new LinkedHashSet<>();
        for (Room room : candidates) {
            if (exclude.contains(room.getId()) || selectedIds.contains(room.getId())) continue;
            selected.add(room);
            selectedIds.add(room.getId());
            if (selected.size() == MAX_SUGGESTIONS) break;
        }
        if (selected.isEmpty()) {
            return new Suggestions(List.of(), source);
        }

        var held = requests.heldRoomIds(selectedIds, Instant.now());
        Map<Long, List<Photo>> photos = new HashMap<>();
        for (var image : images.findByRoomIdInOrderByIdAsc(selectedIds)) {
            photos.computeIfAbsent(image.getRoom().getId(), k -> new ArrayList<>())
                    .add(new Photo(image.getImageUrl(), Boolean.TRUE.equals(image.getIsCover())));
        }

        var content = selected.stream()
                .filter(r -> !held.contains(r.getId()))
                .map(r -> new Suggestion(
                        r.getId(),
                        RoomPrivacy.publicText(r.getRoomName(), r.getAddress()),
                        RoomPrivacy.approximateAddress(r.getAddress()),
                        r.getArea(),
                        r.getPrice(),
                        photos.getOrDefault(r.getId(), List.of()),
                        defaultReasons))
                .toList();
        return new Suggestions(content, source);
    }
}
