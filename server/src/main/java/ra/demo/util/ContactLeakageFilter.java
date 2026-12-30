package ra.demo.util;

import ra.demo.exception.CustomException;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Basic contact sanitizer for public listings and pre-booking messages.
 * Masks standard phone numbers and external web links.
 */
public final class ContactLeakageFilter {
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:0|\\+84)[\\s.-]?\\d{3}[\\s.-]?\\d{3}[\\s.-]?\\d{3}(?!\\d)");
    private static final Pattern URL = Pattern.compile("(?i)(?:https?://|www\\.)\\S+");
    private static final Pattern CONTACT = Pattern.compile(PHONE.pattern() + "|" + URL.pattern(), Pattern.CASE_INSENSITIVE);

    private ContactLeakageFilter() {}

    public static boolean containsContact(String text) {
        return text != null && CONTACT.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC)).find();
    }

    public static String mask(String text) {
        if (text == null) return null;
        var matcher = CONTACT.matcher(Normalizer.normalize(text, Normalizer.Form.NFKC));
        return matcher.find() ? matcher.replaceAll("***") : text;
    }

    public static void validateListing(String... fields) {
        for (String field : fields) {
            if (containsContact(field)) {
                throw new CustomException("Vui lòng không chèn số điện thoại hoặc đường dẫn liên hệ trực tiếp trong nội dung tin đăng.");
            }
        }
    }
}
