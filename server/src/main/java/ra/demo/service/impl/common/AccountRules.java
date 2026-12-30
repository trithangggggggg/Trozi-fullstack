package ra.demo.service.impl.common;

import java.util.Locale;
import ra.demo.exception.CustomException;
import ra.demo.model.enums.UserRole;

final class AccountRules {
    private AccountRules() {}

    static UserRole role(String value) {
        if (value == null || value.isBlank()) throw CustomException.invalid("Vai trò không hợp lệ.");
        try {
            return UserRole.valueOf(value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw CustomException.invalid("Vai trò không hợp lệ.");
        }
    }

    static void validateEmailDomain(String email) {
        if (email == null) {
            throw CustomException.invalid("Email không được để trống.");
        }
        String emailClean = email.toLowerCase(Locale.ROOT).trim();

        // 1. Basic format
        String emailRegex = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,6}$";
        if (!emailClean.matches(emailRegex)) {
            throw CustomException.invalid("Email không đúng định dạng.");
        }

        // 2. Typos
        if (emailClean.endsWith("@gamil.com") || emailClean.endsWith("@gmal.com") ||
            emailClean.endsWith("@gamil.co") || emailClean.endsWith("@yaho.com") ||
            emailClean.endsWith("@yaho.co") || emailClean.endsWith("@hotamil.com") ||
            emailClean.endsWith("@outlok.com")) {
            throw CustomException.invalid("Email chứa lỗi chính tả (ví dụ: gamil.com, gmal.com). Vui lòng kiểm tra lại.");
        }

        // 3. Domain suffix check
        String domain = emailClean.substring(emailClean.indexOf("@") + 1);
        if (!domain.endsWith(".com") && !domain.endsWith(".vn") &&
            !domain.endsWith(".edu") && !domain.endsWith(".net") &&
            !domain.endsWith(".org")) {
            throw CustomException.invalid("Email phải sử dụng các đuôi tên miền hợp lệ (như .com, .vn, .edu, .net, .org).");
        }
    }
}
