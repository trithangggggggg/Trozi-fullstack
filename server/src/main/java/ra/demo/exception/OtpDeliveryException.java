package ra.demo.exception;

public final class OtpDeliveryException extends IllegalStateException {
    public OtpDeliveryException(String reference) {
        super("Không thể gửi email xác minh. Vui lòng thử lại sau. Mã lỗi " + reference);
    }
}
