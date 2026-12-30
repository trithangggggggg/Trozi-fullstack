package ra.demo.service.tenant;

import lombok.RequiredArgsConstructor;

import ra.demo.exception.CustomException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.dto.response.RoomResponse;
import ra.demo.model.entity.Room;
import ra.demo.model.entity.User;
import ra.demo.model.enums.RoomStatus;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.RoomRepository;
import ra.demo.repository.UserRepository;

import java.util.List;

@Service
@RequiredArgsConstructor
public class FavoriteService {

    private final UserRepository userRepository;
    private final RoomRepository roomRepository;
    private final ra.demo.service.common.CommonRoomService roomService;

    private static boolean visible(Room room) {
        return room.getStatus() == RoomStatus.DISPLAYING && !Boolean.TRUE.equals(room.getHiddenByAdmin())
                && room.getLandlord().getStatus() == UserStatus.ACTIVE;
    }

    @Transactional
    public void addFavorite(String email, Long roomId) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy phòng."));

        if (!visible(room)) throw CustomException.notFound("Không tìm thấy phòng.");
        user.getFavoriteRooms().add(room);
        userRepository.save(user);
    }

    @Transactional
    public void removeFavorite(String email, Long roomId) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        Room room = roomRepository.findById(roomId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy phòng."));

        user.getFavoriteRooms().remove(room);
        userRepository.save(user);
    }

    @Transactional(readOnly = true)
    public List<RoomResponse> getFavorites(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người dùng."));

        return roomService.mapRooms(user.getFavoriteRooms().stream().filter(FavoriteService::visible).toList());
    }
}

