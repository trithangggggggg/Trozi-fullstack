package ra.demo.service.impl.common;

import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import ra.demo.exception.OtpDeliveryException;
import ra.demo.model.enums.OtpPurpose;
import ra.demo.service.common.EmailService;

import java.util.UUID;

/**
 * Email delivery adapter with local console fallback for portfolio and local development.
 * When app.mail.mock=true (default for local demo) or SMTP credentials are omitted,
 * OTP codes are logged to the application console instead of requiring an external SMTP server.
 */
@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String sender;

    @Value("${app.mail.mock:true}")
    private boolean mockMode;

    public EmailServiceImpl(@Autowired(required = false) JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public void sendCode(String destination, OtpPurpose purpose, String action, String code) {
        String title = switch (purpose) {
            case REGISTER -> "Xác minh đăng ký";
            case LOGIN_DEVICE -> "Xác minh đăng nhập";
            case RESET_PASSWORD -> "Đặt lại mật khẩu";
            case CHANGE_PASSWORD -> "Đổi mật khẩu";
            case CHANGE_EMAIL -> "Đổi địa chỉ email";
            case VERIFY_NEW_EMAIL -> "Xác minh email mới";
            case CHANGE_BANK -> "Đổi tài khoản nhận tiền";
        };

        if (mockMode || mailSender == null || sender == null || sender.isBlank()) {
            log.info("[LOCAL-MAIL-DEMO] to={} purpose={} action=\"{}\" otp={}", destination, purpose, action, code);
            return;
        }

        String warning = "Không chia sẻ mã này với bất kỳ ai. Nếu bạn không yêu cầu, hãy bỏ qua email này.";
        String plain = title + "\nMã xác minh để " + action + ": " + code + "\nMã có hiệu lực 5 phút. " + warning;
        String html = """
                <html lang="vi"><body style="margin:0;background:#f1f8f4;font:16px/1.55 Arial,sans-serif;color:#132b23">
                <div style="max-width:460px;margin:24px auto;padding:28px;border-radius:16px;background:white;border-top:5px solid #117445">
                <h2>Trozi - %s</h2><p>Dùng mã sau để %s.</p>
                <div dir="ltr" style="font:bold 32px monospace;text-align:center;letter-spacing:6px;color:#075633;background:#e4f6eb;padding:18px;border-radius:12px">%s</div>
                <p>Mã có hiệu lực <b>5 phút</b>. Chỉ sử dụng mã mới nhất.</p>
                <p style="color:#475d55;font-size:14px;border-top:1px solid #d7e7de;padding-top:16px">%s</p>
                </div></body></html>
                """.formatted(title, HtmlUtils.htmlEscape(action), code, warning);
        try {
            var message = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(message, MimeMessageHelper.MULTIPART_MODE_MIXED, "UTF-8");
            helper.setFrom(sender);
            helper.setTo(destination);
            helper.setSubject("Trozi | " + title);
            helper.setText(plain, html);
            mailSender.send(message);
        } catch (MessagingException | RuntimeException ex) {
            String reference = UUID.randomUUID().toString().substring(0, 8);
            Throwable cause = NestedExceptionUtils.getMostSpecificCause(ex);
            log.warn("OTP delivery failed ref={} type={} cause={}", reference,
                    ex.getClass().getSimpleName(), cause.getClass().getSimpleName());
            throw new OtpDeliveryException(reference);
        }
    }
}
