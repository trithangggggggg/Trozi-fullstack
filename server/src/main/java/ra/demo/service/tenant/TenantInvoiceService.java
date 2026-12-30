package ra.demo.service.tenant;

import ra.demo.model.enums.InvoiceStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import ra.demo.model.dto.response.InvoiceResponse;

public interface TenantInvoiceService {
    Page<InvoiceResponse> getTenantInvoices(Long tenantId, InvoiceStatus status, String search, Pageable pageable);
    void tenantConfirmPayment(Long tenantId, Long invoiceId, Long version);
    @org.springframework.transaction.annotation.Transactional
    default void tenantConfirmPayment(Long tenantId, Long invoiceId) {
        tenantConfirmPayment(tenantId, invoiceId, null);
    }
}
