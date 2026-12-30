package ra.demo.repository;

import ra.demo.model.enums.RoomType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import ra.demo.model.entity.Room;
import ra.demo.model.enums.RoomStatus;
import ra.demo.model.entity.User;

import java.util.List;
import java.util.Set;

@Repository
public interface RoomRepository extends JpaRepository<Room, Long> {

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Room r WHERE r.id = :id")
    java.util.Optional<Room> findForMediaUpdate(@Param("id") Long id);

    List<Room> findTop6ByStatusOrderByCreatedAtDescIdDesc(RoomStatus status);

    List<Room> findAllByLandlord(User landlord);
    boolean existsByLandlordIdAndStatusInAndCreatedAtBefore(Long id, List<RoomStatus> statuses, java.time.LocalDateTime end);

    Page<Room> findAllByLandlord(User landlord, Pageable pageable);

    @Query("SELECT r FROM Room r WHERE " +
            "(:status IS NULL OR r.status = :status) AND " +
            "(:landlordId IS NULL OR r.landlord.id = :landlordId) AND " +
            "(:search IS NULL OR LOWER(r.roomName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')) " +
            "OR LOWER(r.address) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))")
    Page<Room> searchAllRooms(@Param("status") RoomStatus status,
                              @Param("landlordId") Long landlordId,
                              @Param("search") String search,
                              Pageable pageable);

    @Query("select r from User u join u.favoriteRooms r where u.id = :tenant and r.status = 'DISPLAYING' " +
           "and coalesce(r.sampleListing,false) = false and coalesce(r.hiddenByAdmin,false) = false " +
           "and r.landlord.status = 'ACTIVE' order by r.id desc")
    java.util.List<Room> favoriteExamples(@Param("tenant") Long tenant, Pageable limit);

    @Query("""
        select f.id from User u join u.favoriteRooms f where u.id = :tenant
        union select q.room.id from RentalRequest q where q.tenant.id = :tenant
            and q.status in ('PENDING','ACCEPTED','DEPOSIT_SUBMITTED','DEPOSIT_CONFIRMED')
        union select c.room.id from Contract c where c.tenant.id = :tenant
            and c.status in ('PENDING','PENDING_CONFIRM','ACTIVE')
        """)
    java.util.Set<Long> roomsInProgress(@Param("tenant") Long tenant);

    String TENANT_FILTERS = """
            r.status = 'DISPLAYING' AND COALESCE(r.hiddenByAdmin, false) = false
            AND r.landlord.status = ra.demo.model.enums.UserStatus.ACTIVE
            AND (:roomType IS NULL OR r.roomType = :roomType)
            AND (CAST(:search AS string) IS NULL
                OR LOWER(r.address) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%'))
                OR LOWER(r.roomName) LIKE LOWER(CONCAT('%', CAST(:search AS string), '%')))
            AND (:priceMin IS NULL OR r.price >= :priceMin)
            AND (:priceMax IS NULL OR r.price <= :priceMax)
            AND (:areaMin IS NULL OR r.area >= :areaMin)
            AND (:areaMax IS NULL OR r.area <= :areaMax)
            AND (CAST(:minCapacity AS integer) IS NULL OR r.maxCapacity >= :minCapacity)
            AND (:verifiedOnly = false OR r.landlord.ekycStatus = ra.demo.model.enums.EkycStatus.VERIFIED)
            AND (CAST(:floorMin AS integer) IS NULL OR r.floorNumber >= :floorMin)
            AND (CAST(:floorMax AS integer) IS NULL OR r.floorNumber <= :floorMax)
            AND (CAST(:minRating AS double) IS NULL OR
                (SELECT COALESCE(AVG(rv.rating), 0.0) FROM Review rv WHERE rv.room.id = r.id) >= :minRating)
            """;

    // Standard deterministic ordering is provided via Pageable (defaults to newest listings first).
    String DISCOVERY_FILTERS = """
            AND (:maxTotal = 0.0 OR ((r.maxCapacity IS NULL OR r.maxCapacity >= :residents)
                AND r.price + :kwh * coalesce(r.electricityPrice,3500.0)
                  + :residents * 3 * coalesce(r.waterPrice,25000.0) + coalesce(r.internetPrice,0.0)
                  + :residents * coalesce(r.cleaningFee,0.0) + coalesce(r.parkingFee,0.0) <= :maxTotal))
            AND (:openOnly = false OR (coalesce(r.sampleListing,false) = false AND NOT EXISTS
                (SELECT h.id FROM RentalRequest h WHERE h.room.id = r.id AND
            """ + RentalRequestRepository.BLOCKING_HOLD + """
                )))
            AND (:newOnly = false OR (r.publishedAt >= :since AND r.publishedAt < :now))
            """;

    @Query("SELECT r FROM Room r WHERE " + TENANT_FILTERS + DISCOVERY_FILTERS +
            "AND " +
            "(:amenityCount IS NULL OR :amenityCount = 0L OR " +
            "  (SELECT COUNT(DISTINCT am.id) FROM Room rm JOIN rm.amenities am WHERE rm.id = r.id AND am.id IN :amenityIds) = :amenityCount) AND " +
            "(:radius = 0.0 OR " +
            "  (r.latitude IS NOT NULL AND r.longitude IS NOT NULL AND " +
            "  (6371 * acos(greatest(-1.0, least(1.0, cos(radians(:lat)) * cos(radians(r.latitude)) * cos(radians(r.longitude) - radians(:lng)) + sin(radians(:lat)) * sin(radians(r.latitude)))))) <= :radius))")
    Page<Room> searchRoomsForTenant(@Param("search") String search, @Param("roomType") RoomType roomType,
                                    @Param("priceMin") Double priceMin,
                                    @Param("priceMax") Double priceMax,
                                    @Param("areaMin") Double areaMin,
                                    @Param("areaMax") Double areaMax,
                                    @Param("minCapacity") Integer minCapacity,
                                    @Param("verifiedOnly") boolean verifiedOnly,
                                    @Param("floorMin") Integer floorMin,
                                    @Param("floorMax") Integer floorMax,
                                    @Param("minRating") Double minRating,
                                    @Param("amenityIds") Set<Long> amenityIds,
                                    @Param("amenityCount") Long amenityCount,
                                    @Param("lat") double lat,
                                    @Param("lng") double lng,
                                    @Param("radius") double radius,
                                    @Param("maxTotal") double maxTotal, @Param("residents") int residents,
                                    @Param("kwh") int kwh, @Param("openOnly") boolean openOnly,
                                    @Param("newOnly") boolean newOnly, @Param("since") java.time.Instant since,
                                    @Param("now") java.time.Instant now,
                                    Pageable pageable);

    @Query("SELECT r FROM Room r WHERE " + TENANT_FILTERS)
    Page<Room> searchRoomsForTenantSimple(@Param("search") String search, @Param("roomType") RoomType roomType,
                                          @Param("priceMin") Double priceMin,
                                          @Param("priceMax") Double priceMax,
                                          @Param("areaMin") Double areaMin,
                                          @Param("areaMax") Double areaMax,
                                          @Param("minCapacity") Integer minCapacity,
                                          @Param("verifiedOnly") boolean verifiedOnly,
                                          @Param("floorMin") Integer floorMin,
                                          @Param("floorMax") Integer floorMax,
                                          @Param("minRating") Double minRating,
                                          Pageable pageable);
}


