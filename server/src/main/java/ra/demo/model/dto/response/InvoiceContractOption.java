package ra.demo.model.dto.response;

import java.time.LocalDate;

public record InvoiceContractOption(Long id, String roomName, String tenantName, Double internetPrice,
                                    Double cleaningFee, Integer headcount, LocalDate startDate, LocalDate endDate,
                                    Double electricityPrice, Double waterPrice) {}
