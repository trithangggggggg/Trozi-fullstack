package ra.demo.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import ra.demo.model.entity.LeaseEvent;

public interface LeaseEventRepository extends JpaRepository<LeaseEvent, Long> {
    List<LeaseEvent> findByContractIdOrderByIdDesc(Long id);
    List<LeaseEvent> findByContractIdInAndKindAndState(java.util.Collection<Long> ids, LeaseEvent.Kind kind, LeaseEvent.State state);

    boolean existsByContractId(Long contractId);
}
