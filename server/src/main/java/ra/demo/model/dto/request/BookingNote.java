package ra.demo.model.dto.request;

import jakarta.validation.constraints.Size;

public record BookingNote(@Size(max=240, message="Lý do tối đa 240 ký tự.") String reason) {}
