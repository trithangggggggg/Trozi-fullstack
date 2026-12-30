package ra.demo.model.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import com.fasterxml.jackson.annotation.JsonIgnore;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import ra.demo.model.enums.UserRole;
import ra.demo.model.enums.UserStatus;
import ra.demo.model.enums.EkycStatus;
import ra.demo.model.enums.AuthProvider;


@Entity
@EntityListeners(ra.demo.security.IdentityCardConverter.class)
@org.hibernate.annotations.DynamicUpdate
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Column(nullable = false, unique = true, length = 100)
    private String email;

    @Column(name = "phone_number", nullable = false, unique = true, length = 15)
    private String phoneNumber;

    @JsonIgnore
    @Column(nullable = false)
    private String password;

    @JsonIgnore
    @Column(name = "session_version", nullable = false, columnDefinition = "bigint default 0")
    private long sessionVersion;

    public void revokeSessions() {
        sessionVersion++;
    }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private UserStatus status;

    private String avatar;

    @JsonIgnore
    @Column(name = "mascot_color", length = 16)
    private String mascotColor;

    @JsonIgnore
    @Column(name = "mascot_x")
    private Double mascotX;

    @JsonIgnore
    @Column(name = "mascot_y")
    private Double mascotY;

    @Column(name = "id_card_front")
    private String idCardFront;

    @Column(name = "id_card_back")
    private String idCardBack;

    @Enumerated(EnumType.STRING)
    @Column(name = "ekyc_status", nullable = false, length = 20)
    @Builder.Default
    private EkycStatus ekycStatus = EkycStatus.UNVERIFIED;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider", length = 20)
    @Builder.Default
    private AuthProvider provider = AuthProvider.LOCAL;

    @JsonIgnore
    @Column(name = "provider_id")
    private String providerId;

    @JsonIgnore
    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "favorites",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "room_id")
    )
    @Builder.Default
    private Set<Room> favoriteRooms = new HashSet<>();

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;


    @Column(name = "dob")
    private String dob;

    @Column(name = "hktt", length = 255)
    private String hktt;

    @Convert(converter = ra.demo.security.IdentityCardConverter.class)
    @Column(name = "id_card_number", length = 255)
    private String idCardNumber;

    @JsonIgnore
    @Column(name = "id_card_hash", length = 128)
    private String idCardHash;

    private LocalDateTime ekycVerifiedAt;

    @Builder.Default
    @Column(nullable = false, columnDefinition = "integer default 80")
    private int reputationScore = 80;

    @Column(name = "id_card_date")
    private String idCardDate;

    @Column(name = "id_card_place", length = 255)
    private String idCardPlace;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_account_number", length = 30)
    private String bankAccountNumber;

    @Column(name = "bank_account_name", length = 100)
    private String bankAccountName;
}

