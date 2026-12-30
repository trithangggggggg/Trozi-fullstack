package ra.demo.service.common;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.model.entity.Room;
import ra.demo.repository.RoomRepository;

@Service
@RequiredArgsConstructor
public class RoomFinder {
    private final RoomRepository rooms;

    public Page<Room> find(RoomCriteria c, Instant since, Instant now, Pageable pageable) {
        c.validate();
        String search = normalizeSearchTerm(c.search());
        boolean verified = Boolean.TRUE.equals(c.verifiedOnly());
        if (pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by("createdAt", "id").descending());
        }
        Integer capacity = c.minCapacity() == null || c.minCapacity() <= 0 ? null : c.minCapacity();
        Double rating = c.minRating() == null || c.minRating() <= 0 ? null : c.minRating();
        Set<Long> amenities = c.amenityIds() == null ? Set.of() : c.amenityIds();
        boolean availableOnly = since != null || Boolean.TRUE.equals(c.availableOnly());
        if (amenities.isEmpty() && c.radius() == null && c.budget() == null && !availableOnly)
            return rooms.searchRoomsForTenantSimple(search,c.roomType(),c.priceMin(),c.priceMax(),c.areaMin(),c.areaMax(),
                    capacity,verified,c.floorMin(),c.floorMax(),rating,pageable);
        // A validated radius is always positive. Bind numeric values even without a location:
        // PostgreSQL cannot infer a floating-point type for an untyped NULL inside radians().
        boolean nearby = c.radius() != null;
        return rooms.searchRoomsForTenant(search,c.roomType(),c.priceMin(),c.priceMax(),c.areaMin(),c.areaMax(),
                capacity,verified,c.floorMin(),c.floorMax(),rating,amenities,(long)amenities.size(),
                nearby ? c.lat() : 0d, nearby ? c.lng() : 0d, nearby ? c.radius() : 0d,
                c.budget()==null ? 0d : c.budget()*c.residents(),c.residents(),
                c.kwh(),availableOnly,since!=null,since==null ? Instant.EPOCH : since,now,pageable);
    }

    private String normalizeSearchTerm(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        if (trimmed.isEmpty()) return null;
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "tp hcm", "tp.hcm", "tp. hcm", "tphcm", "hcm", "sài gòn", "sai gon", "sg",
                 "ho chi minh", "tp ho chi minh", "tp. ho chi minh", "thành phố hồ chí minh", "tp hồ chí minh" -> "Hồ Chí Minh";
            case "ha noi", "tp ha noi", "tp. ha noi", "tp hà nội", "tp. hà nội", "thành phố hà nội", "hn" -> "Hà Nội";
            case "da nang", "tp da nang", "tp. da nang", "tp đà nẵng", "tp. đà nẵng", "thành phố đà nẵng", "dn" -> "Đà Nẵng";
            case "thu duc", "tp thu duc", "tp. thu duc", "thành phố thủ đức" -> "Thủ Đức";
            case "cau giay", "quan cau giay" -> "Cầu Giấy";
            case "dong da", "quan dong da" -> "Đống Đa";
            case "thanh xuan", "quan thanh xuan" -> "Thanh Xuân";
            case "hai ba trung", "quan hai ba trung", "hbt" -> "Hai Bà Trưng";
            case "ba dinh", "quan ba dinh" -> "Ba Đình";
            case "hoan kiem", "quan hoan kiem" -> "Hoàn Kiếm";
            case "tay ho", "quan tay ho" -> "Tây Hồ";
            case "hoang mai", "quan hoang mai" -> "Hoàng Mai";
            case "long bien", "quan long bien" -> "Long Biên";
            case "ha dong", "quan ha dong" -> "Hà Đông";
            case "nam tu liem", "my dinh" -> "Nam Từ Liêm";
            case "bac tu liem" -> "Bắc Từ Liêm";
            case "binh thanh", "quan binh thanh" -> "Bình Thạnh";
            case "go vap", "quan go vap" -> "Gò Vấp";
            case "tan binh", "quan tan binh" -> "Tân Bình";
            case "phu nhuan", "quan phu nhuan" -> "Phú Nhuận";
            case "q1", "quan 1" -> "Quận 1";
            case "q3", "quan 3" -> "Quận 3";
            case "q7", "quan 7" -> "Quận 7";
            case "q10", "quan 10" -> "Quận 10";
            default -> trimmed;
        };
    }

}
