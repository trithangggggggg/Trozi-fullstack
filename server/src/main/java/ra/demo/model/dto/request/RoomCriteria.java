package ra.demo.model.dto.request;

import java.util.Set;
import java.util.stream.Stream;
import ra.demo.exception.CustomException;
import ra.demo.model.enums.RoomType;

/** Same criteria for manual searches and opt-in alerts. Budget is per resident, in VND. */
public record RoomCriteria(String search, RoomType roomType, Double priceMin, Double priceMax,
        Double areaMin, Double areaMax, Integer minCapacity, Boolean verifiedOnly, Integer floorMin,
        Integer floorMax, Double minRating, Set<Long> amenityIds, Double lat, Double lng, Double radius,
        Long budget, Integer people, String usage, Boolean availableOnly) {

    public RoomCriteria openOnly() {
        return new RoomCriteria(search,roomType,priceMin,priceMax,areaMin,areaMax,minCapacity,verifiedOnly,
                floorMin,floorMax,minRating,amenityIds,lat,lng,radius,budget,people,usage,true);
    }

    public static RoomCriteria available() {
        return availableNear(null, null);
    }

    public static RoomCriteria availableNear(Double lat, Double lng) {
        boolean valid = lat != null && lng != null && Double.isFinite(lat) && Double.isFinite(lng)
                && Math.abs(lat) <= 90 && Math.abs(lng) <= 180;
        return new RoomCriteria(null,null,null,null,null,null,null,null,null,null,null,null,
                valid ? lat : null, valid ? lng : null, valid ? 10d : null, null,null,null,true);
    }

    public void validate() {
        if (search != null && search.length() > 200 || amenityIds != null && amenityIds.size() > 100
                || Stream.of(priceMin,priceMax,areaMin,areaMax,minRating,lat,lng,radius)
                    .anyMatch(v -> v != null && !Double.isFinite(v)))
            throw new CustomException("Bộ lọc không hợp lệ.",400);
        if (budget != null && (budget < 1 || budget > 9999999999L)
                || people != null && (people < 1 || people > 4)
                || usage != null && !Set.of("low","medium","high").contains(usage))
            throw new CustomException("Kiểm tra ngân sách, số người ở và mức dùng điện.",400);
        if (radius != null && (lat == null || lng == null || radius <= 0 || radius > 200
                || Math.abs(lat) > 90 || Math.abs(lng) > 180))
            throw new CustomException("Tâm hoặc bán kính tìm kiếm không hợp lệ.",400);
    }

    public int residents() { return people == null ? 1 : people; }
    public int kwh() {
        int base = "low".equals(usage) ? 60 : "high".equals(usage) ? 160 : 100;
        return base + (residents() - 1) * 35;
    }
}
