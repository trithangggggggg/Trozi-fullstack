package ra.demo.exception;

/** A deliberate, client-safe business rejection. Never include infrastructure messages. */
public class CustomException extends RuntimeException {
    private final int status;

    public CustomException(String message) {
        this(message, 400);
    }

    public CustomException(String message, int status) {
        super(message);
        this.status = status;
    }

    public int getStatus() {
        return status;
    }

    public static CustomException invalid(String message) {
        return new CustomException(message, 400);
    }

    public static CustomException unauthorized(String message) {
        return new CustomException(message, 401);
    }

    public static CustomException forbidden(String message) {
        return new CustomException(message, 403);
    }

    public static CustomException notFound(String message) {
        return new CustomException(message, 404);
    }

    public static CustomException conflict(String message) {
        return new CustomException(message, 409);
    }
}
