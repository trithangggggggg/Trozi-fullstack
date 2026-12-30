package ra.demo.model.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Entity
@Getter @Setter
@Table(name="saved_room_searches",indexes={
        @Index(name="ix_search_alert_due",columnList="next_check"),
        @Index(name="ix_search_tenant",columnList="tenant_id")})
public class SavedRoomSearch {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
    @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="tenant_id") private User tenant;
    @Column(nullable=false,length=60) private String name;
    @Column(nullable=false,length=5000) private String criteria;
    @Column(nullable=false) private Instant checkedThrough;
    private Instant nextCheck;
}
