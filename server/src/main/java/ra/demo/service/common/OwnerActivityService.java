package ra.demo.service.common;

import java.time.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.dto.response.OwnerActivity;
import ra.demo.model.dto.response.OwnerActivity.Rate;
import ra.demo.model.entity.RentalRequest;
import ra.demo.model.entity.RequestOutcome;
import ra.demo.repository.*;

@Service
@RequiredArgsConstructor
public class OwnerActivityService {
    private final RequestOutcomeRepository outcomes;
    private final RentalRequestRepository requests;
    private final ContractRepository contracts;

    // Called under the request lock. A rescheduled viewing must not count twice.
    public void recordFirst(RentalRequest request, boolean responded) {
        if (request.getStageDeadline() == null || request.getRoom().isSampleListing()
                || outcomes.existsById(request.getId())) return;
        var outcome = new RequestOutcome();
        outcome.setRequestId(request.getId());
        outcome.setLandlordId(request.getRoom().getLandlord().getId());
        outcome.setRecordedAt(responded ? Instant.now() : request.getStageDeadline());
        outcome.setResponded(responded);
        outcomes.save(outcome);
    }

    @Transactional(readOnly = true)
    public OwnerActivity summary(Long owner) {
        var today = LocalDate.now(PaymentTerms.ZONE);
        var since = today.minusDays(89);
        var responses = outcomes.responses(owner, since.atStartOfDay(PaymentTerms.ZONE).toInstant());
        var cancellations = requests.paidCancellations(owner, since.atStartOfDay());
        // Observe only stays with a complete seven-day window, including outstanding refunds.
        var refunds = contracts.refundTimings(owner, since, today.minusDays(8));
        long timely = refunds.stream().filter(r -> r.getReleasedAt() != null
                && !r.getReleasedAt().toLocalDate().isAfter(r.getReturnedOn().plusDays(7))).count();
        return new OwnerActivity(responses.rate(), cancellations.rate(), new Rate(timely, refunds.size()));
    }
}
