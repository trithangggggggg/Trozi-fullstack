package ra.demo.model.dto.response;

import java.time.LocalDate;
import ra.demo.model.enums.InvoiceStatus;

public record Receivable(Long id, Long contractId, String roomName, String roomNumber, String tenantName,
                         Integer month, Integer year, LocalDate dueDate, Double totalAmount, InvoiceStatus status) {}
