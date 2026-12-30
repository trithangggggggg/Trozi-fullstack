package ra.demo.model.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Entity
@Table(name = "lease_events", indexes = @Index(name="ix_lease_history",columnList="contract_id,id"))
@Getter @Setter
public class LeaseEvent {
    public enum Kind { RENEW, MOVE_IN, NOTICE, CANCEL_NOTICE, MOVE_OUT }
    public enum State { PENDING, ACCEPTED, REJECTED, WITHDRAWN }

    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch=FetchType.LAZY, optional=false)
    @JoinColumn(name="contract_id")
    private Contract contract;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20)
    private Kind kind;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20)
    private State state = State.PENDING;
    @Column(nullable=false) private Long authorId;
    @Column(nullable=false) private Instant createdAt = Instant.now();
    @Column(nullable=false) private LocalDate effectiveDate;
    @Column(nullable=false) private LocalDate previousEnd;
    @Column(length=1500) private String notes;
    @Column(length=1000) private String inventory;
    private Integer keyCount;
    private Double electricity;
    private Double water;
    private Instant decidedAt;
    private Long decidedBy;
    @Column(length=500) private String response;
    @Column(nullable=false) private int photoCount;
    @ElementCollection
    @CollectionTable(name="lease_photos", joinColumns=@JoinColumn(name="event_id"))
    @OrderColumn(name="photo_no")
    @Column(name="jpeg",columnDefinition="text",nullable=false)
    private List<String> photos = new ArrayList<>();
}
