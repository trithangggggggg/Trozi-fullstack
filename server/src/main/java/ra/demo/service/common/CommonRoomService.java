package ra.demo.service.common;

import java.util.List;
import ra.demo.model.dto.request.RoomCriteria;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import ra.demo.model.dto.response.RoomResponse;
import ra.demo.model.entity.Room;

public interface CommonRoomService {
    RoomResponse getRoomDetails(Long id);
    Page<RoomResponse> searchRooms(RoomCriteria criteria, Pageable pageable);
    Page<RoomResponse> mapRooms(Page<Room> page);
    List<RoomResponse> mapRooms(List<Room> rooms);
    RoomResponse mapToRoomResponse(Room room);
}
