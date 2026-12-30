package ra.demo.service.impl.common;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import ra.demo.exception.CustomException;
import ra.demo.service.common.UploadService;
import ra.demo.util.FileValidationUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Local filesystem media storage adapter for portfolio and local development use.
 * Stores validated images and videos under the local uploads directory served at /uploads/**.
 */
@Service
public class UploadServiceImpl implements UploadService {

    private static final long MAX_IMAGE_FILE_SIZE = 10L * 1024 * 1024; // 10MB
    private static final long MAX_VIDEO_FILE_SIZE = 50L * 1024 * 1024; // 50MB
    private static final List<String> ALLOWED_CONTENT_TYPES = Arrays.asList(
            "image/jpeg", "image/png", "image/webp", "image/gif"
    );

    private final Path rootDir;

    public UploadServiceImpl(@Value("${app.storage.local-dir:uploads}") String storageDir) {
        this.rootDir = Paths.get(storageDir).toAbsolutePath().normalize();
    }

    @Override
    public String uploadImage(MultipartFile file) throws IOException {
        FileValidationUtils.validateImageFile(file);

        if (file.getSize() > MAX_IMAGE_FILE_SIZE) {
            throw CustomException.invalid("Kích thước tệp tin vượt quá giới hạn cho phép (tối đa 10MB)");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase())) {
            throw CustomException.invalid(
                    "Định dạng tệp tin không được hỗ trợ. Chỉ chấp nhận: JPEG, PNG, WebP, GIF"
            );
        }

        String ext = switch (contentType.toLowerCase()) {
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            case "image/gif" -> ".gif";
            default -> ".jpg";
        };
        return saveFile("images", UUID.randomUUID() + ext, file.getBytes());
    }

    @Override
    public String uploadRoomVideo(MultipartFile file) throws IOException {
        if (file.isEmpty() || file.getSize() > MAX_VIDEO_FILE_SIZE) {
            throw CustomException.invalid("Video phải có dung lượng từ 1 byte đến 50 MB.");
        }
        byte[] data = file.getBytes();
        boolean mp4 = "video/mp4".equals(file.getContentType()) && data.length >= 12
                && data[4] == 'f' && data[5] == 't' && data[6] == 'y' && data[7] == 'p';
        boolean webm = "video/webm".equals(file.getContentType()) && data.length >= 4
                && data[0] == 0x1a && data[1] == 0x45 && (data[2] & 0xff) == 0xdf && (data[3] & 0xff) == 0xa3;
        if (!mp4 && !webm) {
            throw CustomException.invalid("Vui lòng chọn video MP4 hoặc WebM hợp lệ.");
        }
        String ext = mp4 ? ".mp4" : ".webm";
        return saveFile("videos", UUID.randomUUID() + ext, data);
    }

    @Override
    public void deleteImage(String publicId) throws IOException {
        if (publicId == null || publicId.isBlank()) return;
        String relative = publicId.startsWith("/uploads/") ? publicId.substring("/uploads/".length()) : publicId;
        Path target = rootDir.resolve(relative).normalize();
        if (target.startsWith(rootDir)) {
            Files.deleteIfExists(target);
        }
    }

    private String saveFile(String folder, String filename, byte[] bytes) throws IOException {
        Path dir = rootDir.resolve(folder).normalize();
        Files.createDirectories(dir);
        Path target = dir.resolve(filename).normalize();
        if (!target.startsWith(rootDir)) {
            throw CustomException.invalid("Đường dẫn tệp tin không hợp lệ.");
        }
        Files.write(target, bytes);
        return "/uploads/" + folder + "/" + filename;
    }
}
