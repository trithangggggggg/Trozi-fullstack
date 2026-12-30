package ra.demo.service.common;

import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.*;
import ra.demo.repository.*;

import static ra.demo.model.enums.ReputationEvent.*;

/**
 * Portfolio edition reputation service.
 * Tracks basic landlord activity score updates clamped between 0 and 100.
 */
@Service
@Transactional
@RequiredArgsConstructor
public class ReputationService {
    private final OwnerActivityService activity;
    private final UserRepository users;
    private final ReputationLogRepository logs;
    private final EntityManager em;

    public record Entry(ReputationEvent event, int delta, int scoreAfter, Instant occurredAt) {}
    public record Summary(int score, List<Entry> history, ra.demo.model.dto.response.OwnerActivity activity) {}

    @Transactional(readOnly = true)
    public Summary summary(Long id) {
        var user = users.findById(id).orElseThrow();
        var history = logs.findByLandlordIdOrderByIdDesc(id, PageRequest.of(0, 20))
                .map(l -> new Entry(l.getEvent(), l.getDelta(), l.getScoreAfter(), l.getOccurredAt()));
        return new Summary(user.getReputationScore(), history.getContent(), activity.summary(id));
    }

    private User lock(Long ownerId) {
        em.flush();
        User owner = users.findLockedById(ownerId).orElseThrow();
        em.refresh(owner);
        return owner;
    }

    public void settled(Invoice invoice) {
        if (!Boolean.TRUE.equals(invoice.getIsFirstInvoice()) || !"PLATFORM".equals(invoice.getPaymentRecipient())
                || invoice.getStatus() != InvoiceStatus.PAID) {
            return;
        }
        Contract contract = invoice.getContract();
        if (invoice.getPayoutStatus() == PayoutStatus.DISBURSED) {
            apply(lock(contract.getLandlord().getId()), contract.getTenant().getId(),
                    ESCROW_DISBURSED, contract.getId().toString(), ESCROW_DISBURSED.points);
        } else if (invoice.getPayoutStatus() == PayoutStatus.REFUNDED
                && Boolean.TRUE.equals(invoice.getCancelledBeforeStart())) {
            apply(lock(contract.getLandlord().getId()), contract.getTenant().getId(),
                    EARLY_TERMINATION, contract.getId().toString(), EARLY_TERMINATION.points);
        }
    }

    public void reviewed(Review review) {
        if (!Integer.valueOf(5).equals(review.getRating())) {
            return;
        }
        var contract = review.getContract();
        apply(lock(contract.getLandlord().getId()), contract.getTenant().getId(),
                FIVE_STAR, contract.getId().toString(), FIVE_STAR.points);
    }

    public void viewingPenalty(RentalRequest request, ReputationEvent event) {
        if (event != CANCELLED_VIEWING && event != VERIFIED_MISMATCH && event != OFF_PLATFORM) {
            throw CustomException.invalid("Không phải sự kiện xem phòng");
        }
        apply(lock(request.getRoom().getLandlord().getId()), request.getTenant().getId(),
                event, request.getId().toString(), event.points);
    }

    public void recover(Long ownerId, YearMonth month) {
        User owner = lock(ownerId);
        if (owner.getRole() != UserRole.LANDLORD || owner.getStatus() != UserStatus.ACTIVE
                || owner.getReputationScore() >= 100) {
            return;
        }
        apply(owner, null, MONTHLY_RECOVERY, month.toString(), MONTHLY_RECOVERY.points);
    }

    private void apply(User owner, Long tenant, ReputationEvent event, String reference, int points) {
        String key = event.name() + ":" + reference;
        if (logs.existsByLandlordIdAndEventKey(owner.getId(), key)) {
            return;
        }
        int before = owner.getReputationScore();
        int after = Math.clamp(before + points, 0, 100);
        owner.setReputationScore(after);
        logs.save(ReputationLog.builder()
                .landlordId(owner.getId())
                .tenantId(tenant)
                .event(event)
                .eventKey(key)
                .delta(after - before)
                .scoreAfter(after)
                .occurredAt(Instant.now())
                .build());
    }
}
