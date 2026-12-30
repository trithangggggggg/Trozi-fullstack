package ra.demo.service.landlord;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import ra.demo.model.dto.request.InvoiceRequest;
import ra.demo.model.dto.response.InvoiceContractOption;
import ra.demo.model.dto.response.InvoiceResponse;
import ra.demo.model.dto.response.LandlordRevenue;
import ra.demo.model.enums.InvoiceStatus;

public interface LandlordInvoiceService {
    List<InvoiceContractOption> invoiceOptions(Long landlordId);
    InvoiceResponse previewInvoice(Long landlordId, InvoiceRequest request);
    InvoiceResponse generateInvoice(Long landlordId, InvoiceRequest request);
    Page<InvoiceResponse> getLandlordInvoices(Long landlordId, Integer month, Integer year, InvoiceStatus status, String search, Pageable pageable);
    InvoiceResponse updateInvoice(Long landlordId, Long invoiceId, InvoiceRequest request);
    void deleteInvoice(Long landlordId, Long invoiceId, Long version);
    @org.springframework.transaction.annotation.Transactional
    default void deleteInvoice(Long landlordId, Long invoiceId) {
        deleteInvoice(landlordId, invoiceId, null);
    }
    void markAsPaid(Long landlordId, Long invoiceId);
    LandlordRevenue getRevenueStats(Long landlordId, Integer year);
}

