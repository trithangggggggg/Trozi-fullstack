package ra.demo.scheduler;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ra.demo.repository.RoomWaitRepository;
import ra.demo.repository.SavedRoomSearchRepository;
import ra.demo.service.common.RoomWaitService;
import ra.demo.service.common.SavedSearchService;

@Component
@RequiredArgsConstructor
@Slf4j
public class RoomDiscoveryScheduler {
    private final RoomWaitRepository waits;
    private final RoomWaitService queue;
    private final SavedRoomSearchRepository searches;
    private final SavedSearchService alerts;

    @Scheduled(fixedDelay=60000,initialDelay=30000)
    public void poll() {
        var now=Instant.now();
        for (var id : waits.roomIds()) {
            try { queue.advance(id,now); }
            catch (RuntimeException e) { log.warn("Could not process wait list for room {}",id,e); }
        }
        for (var id : searches.dueIds(now,PageRequest.of(0,200))) {
            try { alerts.check(id,now); }
            catch (RuntimeException e) { log.warn("Could not process search {}",id,e); }
        }
    }
}
