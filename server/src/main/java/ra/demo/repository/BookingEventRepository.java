package ra.demo.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import ra.demo.model.entity.BookingEvent;

public interface BookingEventRepository extends JpaRepository<BookingEvent,Long> {
    List<BookingEvent> findByRequestIdOrderByIdDesc(Long requestId);
}
