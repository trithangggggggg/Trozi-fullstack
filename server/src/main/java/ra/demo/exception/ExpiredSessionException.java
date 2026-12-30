package ra.demo.exception;

/** Expired sessions must commit revocation even though the refresh request is refused. */
public final class ExpiredSessionException extends CustomException {
    public ExpiredSessionException() {
        super("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.", 401);
    }
}
