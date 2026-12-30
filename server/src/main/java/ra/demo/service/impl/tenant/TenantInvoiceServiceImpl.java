package ra.demo.service.impl.tenant;

import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.response.InvoiceResponse;
import ra.demo.model.entity.Invoice;
import ra.demo.model.entity.User;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.model.enums.UserRole;
import ra.demo.repository.InvoiceRepository;
import ra.demo.repository.UserRepository;
import ra.demo.service.common.IdentityService;
import ra.demo.service.common.InvoiceMapper;
import ra.demo.service.common.NotificationService;
import ra.demo.service.common.PaymentTerms;
import ra.demo.service.tenant.TenantInvoiceService;

@Service
@RequiredArgsConstructor
public class TenantInvoiceServiceImpl implements TenantInvoiceService {

    private final InvoiceRepository invoiceRepository;
    private final UserRepository users;
    private final NotificationService notificationService;
    private final IdentityService identities;

    private final InvoiceMapper mapper;

    @Override
    @Transactional(readOnly = true)
    public Page<InvoiceResponse> getTenantInvoices(Long tenantId, InvoiceStatus status, String search, Pageable pageable) {
        return mapper.mapPage(invoiceRepository.searchTenantInvoices(tenantId, status, search.strip(), pageable));
    }

    @Override
    @Transactional
    public void tenantConfirmPayment(Long tenantId, Long invoiceId, Long version) {
        Invoice invoice = invoiceRepository.findLockedById(invoiceId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hóa đơn"));

        if (!invoice.getContract().getTenant().getId().equals(tenantId)) {
            throw CustomException.forbidden("Bạn không có quyền thao tác trên hóa đơn này");
        }

        PaymentTerms.requireVersion(invoice, version);
        if (invoice.getStatus() == InvoiceStatus.CANCELLED) {
            throw CustomException.conflict("Hóa đơn đã hủy");
        }
        if (invoice.getStatus() == InvoiceStatus.PAID) {
            throw CustomException.conflict("Hóa đơn này đã được thanh toán");
        }

        if (invoice.getStatus() == InvoiceStatus.PENDING_CONFIRM) {
            throw CustomException.conflict("Bạn đã báo chuyển khoản rồi, vui lòng chờ bên nhận xác nhận");
        }

        if (!"PLATFORM".equals(invoice.getPaymentRecipient())) identities.requireRecipient(invoice.getContract().getLandlord());
        invoice.setStatus(InvoiceStatus.PENDING_CONFIRM);
        invoice.setTenantConfirmedAt(LocalDateTime.now(PaymentTerms.ZONE));
        invoiceRepository.save(invoice);

        if ("PLATFORM".equals(invoice.getPaymentRecipient())) {
            users.findByRole(UserRole.ADMIN).forEach(admin ->
                notificationService.sendNotification(admin, "Đối soát kỳ đầu", "Khách báo đã chuyển RMHD" + invoiceId, "/admin/wallet"));
            return;
        }
        User landlord = invoice.getContract().getLandlord();
        String tenantName = invoice.getContract().getTenant().getFullName();
        String roomName = invoice.getContract().getRoom().getRoomName();

        notificationService.sendNotification(
                landlord,
                "Khách thuê báo đã chuyển khoản",
                "Khách " + tenantName + " báo đã chuyển khoản tiền phòng " + roomName + " (Tháng " + invoice.getMonth() + "/" + invoice.getYear() + "). Vui lòng kiểm tra tài khoản ngân hàng và xác nhận.",
                "/landlord/invoices"
        );
    }
}
