package ra.demo.model.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Entity
@Getter @Setter
@Table(name="room_waits", uniqueConstraints=@UniqueConstraint(name="uk_wait_tenant_room",columnNames={"tenant_id","room_id"}),
        indexes=@Index(name="ix_room_wait_fifo",columnList="room_id,id"))
public class RoomWait {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="room_id") private Room room;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="tenant_id") private User tenant;
    @Column(nullable=false) private Instant joinedAt = Instant.now();
    private Instant notifiedAt;
}
