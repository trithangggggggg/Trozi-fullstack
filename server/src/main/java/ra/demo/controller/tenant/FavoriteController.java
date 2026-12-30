package ra.demo.controller.tenant;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.model.dto.response.RoomResponse;
import ra.demo.service.tenant.FavoriteService;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/favorites")
@PreAuthorize("hasRole('TENANT')")
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @GetMapping
    public ResponseEntity<?> getFavorites(Principal principal) {
        List<RoomResponse> favorites = favoriteService.getFavorites(principal.getName());
        return ResponseEntity.ok(favorites);
    }

    @PostMapping("/{roomId}")
    public ResponseEntity<?> addFavorite(Principal principal, @PathVariable Long roomId) {
        favoriteService.addFavorite(principal.getName(), roomId);
        return ResponseEntity.ok(new ApiResponse(true, "Đã thêm phòng vào danh sách yêu thích"));
    }

    @DeleteMapping("/{roomId}")
    public ResponseEntity<?> removeFavorite(Principal principal, @PathVariable Long roomId) {
        favoriteService.removeFavorite(principal.getName(), roomId);
        return ResponseEntity.ok(new ApiResponse(true, "Đã xóa phòng khỏi danh sách yêu thích"));
    }
}

