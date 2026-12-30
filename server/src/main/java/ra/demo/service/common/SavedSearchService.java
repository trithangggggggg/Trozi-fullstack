package ra.demo.service.common;

import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.RoomCriteria;
import ra.demo.model.entity.SavedRoomSearch;
import ra.demo.model.enums.*;
import ra.demo.repository.*;

@Service
@RequiredArgsConstructor
@Transactional
public class SavedSearchService {
    private final SavedRoomSearchRepository searches;
    private final UserRepository users;
    private final ObjectMapper json;
    private final RoomFinder finder;
    private final NotificationService notifications;

    public record View(Long id,String name,RoomCriteria filters,boolean alerts) {}

    private View view(SavedRoomSearch row) {
        return new View(row.getId(),row.getName(),json.readValue(row.getCriteria(),RoomCriteria.class),row.getNextCheck()!=null);
    }

    @Transactional(readOnly=true)
    public List<View> mine(Long tenant) {
        return searches.findByTenantIdOrderByIdDesc(tenant).stream().map(this::view).toList();
    }

    public View create(Long tenant,String name,RoomCriteria criteria,boolean alerts) {
        if (criteria==null || name==null || name.isBlank() || name.strip().length()>60)
            throw new CustomException("Đặt tên bộ lọc từ 1 đến 60 ký tự.",400);
        criteria.validate();
        var user=users.findLockedById(tenant).orElseThrow();
        var current=mine(tenant);
        if (current.size()>=10) throw new CustomException("Đã lưu 10 bộ lọc. Hãy xóa bộ lọc không dùng.",409);
        if (current.stream().anyMatch(s -> s.filters().equals(criteria) || s.name().equalsIgnoreCase(name.strip())))
            throw new CustomException("Tên hoặc bộ lọc đã được lưu.",409);
        var row=new SavedRoomSearch();
        row.setName(name.strip());
        row.setTenant(user);
        row.setCriteria(json.writeValueAsString(criteria));
        enable(row,alerts);
        return view(searches.save(row));
    }

    private SavedRoomSearch owned(Long tenant,Long id) {
        return searches.findLockedById(id).filter(s -> s.getTenant().getId().equals(tenant))
                .orElseThrow(() -> new CustomException("Không tìm thấy bộ lọc.",404));
    }

    private void enable(SavedRoomSearch row,boolean enabled) {
        row.setCheckedThrough(Instant.now());
        row.setNextCheck(enabled ? row.getCheckedThrough().plus(Duration.ofMinutes(5)) : null);
    }

    public View toggle(Long tenant,Long id,boolean enabled) {
        var row=owned(tenant,id);
        if (enabled!=(row.getNextCheck()!=null)) enable(row,enabled);
        return view(row);
    }

    public void remove(Long tenant,Long id) {
        searches.delete(owned(tenant,id));
    }

    /** One digest per filter per hour at most. Recheck the cursor under lock on every worker. */
    public void check(Long id,Instant now) {
        var row=searches.findLockedById(id).orElse(null);
        if (row==null || row.getNextCheck()==null || row.getNextCheck().isAfter(now)) return;
        var tenant=row.getTenant();
        if (tenant.getStatus()!=UserStatus.ACTIVE || tenant.getRole()!=UserRole.TENANT) {
            row.setNextCheck(null);
            return;
        }
        var matches=finder.find(view(row).filters(),row.getCheckedThrough(),now,PageRequest.of(0,1,Sort.by("id").descending()));
        if (matches.hasContent()) {
            notifications.sendNotification(tenant,"Có phòng mới phù hợp",
                    matches.getTotalElements()+" tin mới theo bộ lọc “"+row.getName()+"”. Xem phòng mới nhất.",
                    "/rooms/"+matches.getContent().getFirst().getId());
        }
        row.setCheckedThrough(now);
        row.setNextCheck(now.plus(Duration.ofMinutes(matches.hasContent()?60:5)));
    }
}
