package ra.demo.exception;

import jakarta.persistence.OptimisticLockException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import ra.demo.model.dto.response.ApiResponse;
import ra.demo.service.common.OtpPrompt;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {
    private static final String INVALID = "Dữ liệu yêu cầu không hợp lệ.";
    private static final String INTERNAL = "Đã xảy ra lỗi hệ thống. Vui lòng thử lại sau.";

    private static ResponseEntity<ApiResponse> error(int status, String message) {
        return ResponseEntity.status(status).body(new ApiResponse(false, message));
    }

    private static ResponseEntity<?> fields(Map<String, String> errors) {
        String message = errors.values().stream().findFirst().orElse(INVALID);
        return ResponseEntity.badRequest().body(Map.of("success", false, "message", message, "fieldErrors", errors));
    }

    @ExceptionHandler(CustomException.class)
    public ResponseEntity<ApiResponse> business(CustomException ex) {
        return error(ex.getStatus(), ex.getMessage());
    }

    @ExceptionHandler(OtpPrompt.class)
    public ResponseEntity<?> challenge(OtpPrompt prompt) {
        return ResponseEntity.accepted().body(Map.of(
                "otpRequired", true, "message", prompt.getMessage(), "newAddress", prompt.isNewAddress(),
                "destination", prompt.getDestination(), "expiresIn", prompt.getExpiresIn(), "resendIn", prompt.getResendIn()));
    }

    @ExceptionHandler(OtpDeliveryException.class)
    public ResponseEntity<ApiResponse> deliveryFailure(OtpDeliveryException ex) {
        return error(503, ex.getMessage());
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, OptimisticLockException.class,
            PessimisticLockingFailureException.class})
    public ResponseEntity<ApiResponse> concurrentChange() {
        return error(409, "Dữ liệu vừa thay đổi. Vui lòng tải lại trước khi tiếp tục.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse> conflict() {
        return error(409, "Dữ liệu đã tồn tại hoặc xung đột với giao dịch khác.");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> invalidPayload(HttpMessageNotReadableException ex) {
        if (ex.getCause() instanceof tools.jackson.core.JacksonException json && !json.getPath().isEmpty()) {
            String field = json.getPath().getFirst().getPropertyName();
            if (field != null) return fields(Map.of(field, "Sai định dạng. Vui lòng kiểm tra lại giá trị đã nhập."));
        }
        return error(400, INVALID);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> validation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError field : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(field.getField(), Objects.requireNonNullElse(field.getDefaultMessage(), INVALID));
        }
        return fields(errors);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<?> wrongType(MethodArgumentTypeMismatchException ex) {
        return fields(Map.of(ex.getName(), "Sai định dạng tham số."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse> invalidArgument() {
        return error(400, INVALID);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse> accessDenied() {
        return error(403, "Bạn không có quyền thực hiện hành động này.");
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ApiResponse> badCredentials() {
        return error(401, "Email/SĐT hoặc mật khẩu không chính xác.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiResponse> uploadTooLarge() {
        return error(413, "Tệp tải lên vượt quá kích thước cho phép.");
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiResponse> databaseFailure(DataAccessException ex) {
        log.error("Data access failed ({})", ex.getClass().getSimpleName());
        return error(500, "Đã xảy ra lỗi khi xử lý dữ liệu. Vui lòng thử lại sau.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse> unexpected(Exception ex) {
        // Keep framework statuses and headers (e.g. Allow) without echoing arguments or exception text.
        if (ex instanceof ErrorResponse response) {
            int status = response.getStatusCode().value();
            String message = switch (status) {
                case 404 -> "Không tìm thấy tài nguyên.";
                case 405 -> "Phương thức yêu cầu không được hỗ trợ.";
                case 415 -> "Định dạng nội dung không được hỗ trợ.";
                default -> status >= 500 ? INTERNAL : INVALID;
            };
            return ResponseEntity.status(status).headers(response.getHeaders()).body(new ApiResponse(false, message));
        }
        log.error("Unhandled request failure ({}) at {}", ex.getClass().getName(),
                ex.getStackTrace().length == 0 ? "unknown" : ex.getStackTrace()[0]);
        return error(500, INTERNAL);
    }
}
