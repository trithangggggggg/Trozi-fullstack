package ra.demo.model.entity;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;
import ra.demo.model.enums.HoldStage;
import ra.demo.model.enums.RequestStatus;

/** Snapshot of a committed transition. No free-form messages, private feedback or payment details. */
@Entity
@Table(name="booking_events", indexes=@Index(name="ix_booking_events_request", columnList="request_id,id"))
@Getter
@NoArgsConstructor(access=AccessLevel.PROTECTED)
public class BookingEvent {
    public enum Kind {
        VIEWING_REQUESTED, HOLD_REQUESTED, VIEWING_APPROVED, RESCHEDULED,
        INTERESTED, HOLD_APPROVED, REJECTED, CANCELLED, APPROVAL_EXPIRED, PAYMENT_EXPIRED,
        TRANSFER_REPORTED, TRANSFER_MISSING, DEPOSIT_CONFIRMED, ROOM_TAKEN,
        REVIEW_REQUESTED, SIGNING_EXPIRED, SIGNING_RESUMED, OWNER_CANCELLED,
        CREDIT_APPLIED, CREDIT_REVERSED, CREDIT_SETTLED, REFUNDED
    }
    public enum Actor { TENANT, LANDLORD, ADMIN, SYSTEM }

    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false)
    @JoinColumn(name="request_id",nullable=false)
    @org.hibernate.annotations.OnDelete(action=org.hibernate.annotations.OnDeleteAction.CASCADE)
    private RentalRequest request;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=32)
    private Kind kind;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16)
    private Actor actor;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=20)
    private RequestStatus status;
    @Enumerated(EnumType.STRING) @Column(length=24)
    private HoldStage holdStage;
    @Column(nullable=false)
    private Instant occurredAt;
    private Instant viewingAt;
    private Instant stageDeadline;
    @Column(length=255)
    private String reason;

    public BookingEvent(RentalRequest request, Kind kind, Actor actor, String reason) {
        this.request = request;
        this.kind = kind;
        this.actor = actor;
        this.status = request.getStatus();
        this.holdStage = request.getHoldStage();
        this.occurredAt = Instant.now();
        this.viewingAt = request.getViewingAt();
        this.stageDeadline = request.getStageDeadline();
        this.reason = reason;
    }
}
