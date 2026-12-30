package ra.demo.scheduler;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.model.entity.Invoice;
import ra.demo.model.enums.ContractStatus;
import ra.demo.model.enums.InvoiceStatus;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.InvoiceRepository;
import ra.demo.service.common.NotificationService;

import java.time.LocalDate;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class InvoiceScheduler {

    private final ContractRepository contractRepository;
    private final InvoiceRepository invoiceRepository;
    private final NotificationService notificationService;

    /**
     * Chạy mỗi ngày lúc 8h sáng.
     * 1. Nhắc chủ trọ chốt số điện nước (trước 2 ngày đến hạn chu kỳ mới)
     * 2. Đánh dấu hóa đơn quá hạn
     * 3. Tự động hết hạn hợp đồng nếu đã qua endDate
     */
    private static final java.time.ZoneId VN_ZONE = java.time.ZoneId.of("Asia/Ho_Chi_Minh");

    @Scheduled(cron = "0 0 8 * * *", zone = "Asia/Ho_Chi_Minh")
    @Transactional
    public void dailyInvoiceCheck() {
        log.info("=== [InvoiceScheduler] Bắt đầu quét hóa đơn hàng ngày ===");

        markOverdueInvoices();
        autoExpireContracts();
        remindLandlordsToUpdateMeters();

        log.info("=== [InvoiceScheduler] Hoàn tất quét hóa đơn hàng ngày ===");
    }

    /**
     * Nhắc chủ trọ chốt số điện nước.
     * Logic: Với mỗi hợp đồng ACTIVE, lấy ngày bắt đầu (billingDay).
     * Nếu ngày hôm nay + 2 ngày = billingDay (ngày bắt đầu chu kỳ mới) → gửi thông báo.
     */
    private void remindLandlordsToUpdateMeters() {
        LocalDate today = LocalDate.now(VN_ZONE);
        LocalDate reminderTarget = today.plusDays(2);

        for (var reminder : contractRepository.needingMeterReminder(reminderTarget)) {
            String roomName = reminder.getRoomName();
            String roomLabel = roomName != null && roomName.toLowerCase().startsWith("phòng")
                    ? roomName : "Phòng " + roomName;
            log.info("[Nhắc nhở] {} sắp đến hạn thu tiền kỳ {}/{}", roomLabel,
                    reminderTarget.getMonthValue(), reminderTarget.getYear());

            notificationService.sendNotification(
                    reminder.getLandlord(),
                    "Sắp đến hạn thu tiền " + roomLabel,
                    roomLabel + " sắp đến hạn thu tiền kỳ " + reminderTarget.getMonthValue() + "/" + reminderTarget.getYear()
                            + " (còn 2 ngày). Vui lòng chốt chỉ số điện nước và tạo hóa đơn.",
                    "/landlord/invoices"
            );
        }
    }

    /**
     * Đánh dấu các hóa đơn UNPAID đã quá hạn nộp thành OVERDUE.
     */
    private void markOverdueInvoices() {
        LocalDate today = LocalDate.now(VN_ZONE);
        List<Invoice> overdueInvoices = invoiceRepository.findByStatusAndDueDateBefore(InvoiceStatus.UNPAID, today);

        for (Invoice invoice : overdueInvoices) {
            invoice.setStatus(InvoiceStatus.OVERDUE);

            log.info("[Quá hạn] Hóa đơn #{} phòng {} đã quá hạn",
                    invoice.getId(), invoice.getContract().getRoom().getRoomName());

            // Gửi thông báo cho người thuê
            notificationService.sendNotification(
                    invoice.getContract().getTenant(),
                    "Hóa đơn quá hạn",
                    "Hóa đơn phòng " + invoice.getContract().getRoom().getRoomName() + " (Tháng " + invoice.getMonth() + "/" + invoice.getYear() + ") đã quá hạn thanh toán. Vui lòng thanh toán sớm.",
                    "/tenant/invoices"
            );
        }
    }

    /**
     * Tự động hết hạn hợp đồng nếu đã qua endDate
     */
    private void autoExpireContracts() {
        LocalDate today = LocalDate.now(VN_ZONE);
        var reminders = List.of(today.plusDays(30), today.plusDays(15), today.plusDays(7));
        for (Long id : contractRepository.expiringIds(today, reminders)) {
            var c = contractRepository.findLockedById(id).orElse(null);
            if (c == null || c.getStatus() != ContractStatus.ACTIVE) continue;
            long days = java.time.temporal.ChronoUnit.DAYS.between(today,c.getEndDate());
            String title, message;
            if (days < 0) {
                c.setStatus(ContractStatus.EXPIRED);
                title = "Hợp đồng #" + id + " đã hết hạn";
                message = "Hãy đối chiếu điện nước và xác nhận biên bản trả phòng trước khi cho thuê lại.";
            } else if (reminders.contains(c.getEndDate()) && c.getAgreedMoveOut() == null
                    && !today.equals(c.getLastLeaseReminder())) {
                c.setLastLeaseReminder(today);
                title = "Hợp đồng #" + id + " còn " + days + " ngày";
                message = "Hai bên có thể gia hạn hoặc hẹn ngày trả phòng trong mục Hợp đồng.";
            } else continue;
            String content = c.getRoom().getRoomName() + " · " + message;
            notificationService.sendNotification(c.getLandlord(),title,content,"/landlord/contracts");
            notificationService.sendNotification(c.getTenant(),title,content,"/tenant/contracts");
        }
    }
}
