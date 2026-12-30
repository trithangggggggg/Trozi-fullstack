package ra.demo.controller.common;

import lombok.RequiredArgsConstructor;
import ra.demo.model.dto.request.RoomCriteria;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.RoomResponse;
import ra.demo.service.common.CommonRoomService;
import ra.demo.util.FileValidationUtils;

import java.util.Set;

@RestController
@RequestMapping("/api/rooms")
@RequiredArgsConstructor
public class CommonRoomController {

    private final CommonRoomService commonRoomService;

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "price", "area");

    @GetMapping
    public ResponseEntity<?> searchRooms(
            @ModelAttribute RoomCriteria criteria,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "10") int size,
            @RequestParam(value = "sortBy", defaultValue = "ranked") String sortBy,
            @RequestParam(value = "direction", defaultValue = "DESC") String direction) {

        String safeSortBy = ALLOWED_SORT_FIELDS.contains(sortBy) ? sortBy : "createdAt";
        int safePage = Math.max(0, page);
        int safeSize = FileValidationUtils.clampPageSize(size);

        Sort sort = direction.equalsIgnoreCase("ASC") ? Sort.by(safeSortBy).ascending() : Sort.by(safeSortBy).descending();
        sort = sort.and(Sort.by("id").descending());
        Pageable pageable = PageRequest.of(safePage, safeSize, ALLOWED_SORT_FIELDS.contains(sortBy) ? sort : Sort.unsorted());

        Page<RoomResponse> result = commonRoomService.searchRooms(criteria, pageable);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getRoomDetails(@PathVariable Long id) {
        RoomResponse response = commonRoomService.getRoomDetails(id);
        return ResponseEntity.ok(response);
    }
}
