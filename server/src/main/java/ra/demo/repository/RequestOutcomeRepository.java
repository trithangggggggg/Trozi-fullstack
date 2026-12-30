package ra.demo.repository;

import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ra.demo.model.entity.RequestOutcome;
import ra.demo.model.dto.response.OwnerActivity.Rate;

public interface RequestOutcomeRepository extends JpaRepository<RequestOutcome,Long> {
    @Query("""
        select count(case when o.responded = true then 1 end) as hits, count(o) as total
        from RequestOutcome o where o.landlordId = :owner and o.recordedAt >= :since
        """)
    Counts responses(@Param("owner") Long owner, @Param("since") Instant since);

    interface Counts {
        long getHits();
        long getTotal();
        default Rate rate() { return new Rate(getHits(), getTotal()); }
    }
}
