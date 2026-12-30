package ra.demo.service.common;

import java.time.ZonedDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.entity.*;
import ra.demo.model.enums.UserStatus;
import ra.demo.repository.PlatformSettingsRepository;

/**
 * Portfolio edition promotional credit service.
 * Applies a simple configurable flat promotional discount on eligible first invoices.
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class CashbackService {
    private final PlatformSettingsService settings;
    private final PlatformSettingsRepository repository;

    public void prepareDraft(Contract draft, boolean displayedCommercialFees) {
        boolean commercial = settings.current().isCommercialFeesEnabled();
        if (displayedCommercialFees != commercial) {
            throw new CustomException("Biểu phí đã thay đổi. Vui lòng mở lại mẫu hợp đồng để kiểm tra phí.", 409);
        }
        draft.setCommercialFeesEnabled(commercial);
    }

    public void apply(Invoice invoice) {
        Contract contract = invoice.getContract();
        if (!contract.isCommercialFeesEnabled() || !Boolean.TRUE.equals(invoice.getIsFirstInvoice())
                || !"PLATFORM".equals(invoice.getPaymentRecipient()) || invoice.getId() != null
                || invoice.getTenantCashbackAmount() != 0) {
            return;
        }

        PlatformSettings policy = repository.findLockedById(PlatformSettings.ID).orElseThrow();
        if (!policy.isCommercialFeesEnabled() || !policy.isCashbackEnabled()) {
            return;
        }

        User tenant = contract.getTenant();
        User landlord = contract.getLandlord();
        if (tenant.getId().equals(landlord.getId()) || tenant.getStatus() != UserStatus.ACTIVE) {
            return;
        }

        long fee = invoice.getPlatformCommissionAmount().longValue();
        long flatDiscount = Math.min(fee, policy.getCashbackMin());
        if (flatDiscount <= 0) {
            return;
        }

        var now = ZonedDateTime.now(PaymentTerms.ZONE);
        invoice.setTenantCashbackAmount(flatDiscount);
        invoice.setCashbackCardHash(tenant.getIdCardHash());
        invoice.setCashbackEligibleAt(now.toInstant());
        invoice.setTotalAmount(Math.max(0, invoice.getTotalAmount() - flatDiscount));
    }
}
