package ra.demo.model.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** One initial decision per request, retained even if the rejected request is deleted. */
@Entity
@Table(name = "request_outcomes", indexes = @Index(name = "ix_outcome_owner_time", columnList = "landlord_id,recorded_at"))
@Getter
@Setter
public class RequestOutcome {
    @Id @Column(name = "request_id")
    private Long requestId;
    @Column(name = "landlord_id", nullable = false)
    private Long landlordId;
    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;
    @Column(nullable = false)
    private boolean responded;
}
