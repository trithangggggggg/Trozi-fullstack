package ra.demo.service.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import ra.demo.exception.CustomException;
import ra.demo.util.FileValidationUtils;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Local filesystem adapter for moderation evidence attachments in the portfolio edition.
 */
@Slf4j
@Service
public class LeakageEvidenceService {
    private final ObjectMapper json;
    private final Path evidenceDir;

    public LeakageEvidenceService(
            ObjectMapper json,
            @Value("${app.storage.local-dir:uploads}") String storageDir) {
        this.json = json;
        this.evidenceDir = Paths.get(storageDir, "evidence").toAbsolutePath().normalize();
    }

    record Reference(String fileName, String format, boolean appeal) {}
    public record SignedImage(String url, boolean appeal, Instant expiresAt) {}

    private List<Reference> references(String stored) {
        return stored == null ? List.of() : Arrays.asList(json.readValue(stored, Reference[].class));
    }

    int count(String stored) {
        return references(stored).size();
    }

    String append(String stored, List<MultipartFile> images, boolean appeal) {
        if (images == null || images.isEmpty()) return stored;
        var refs = new ArrayList<>(references(stored));
        if (images.size() + refs.stream().filter(ref -> ref.appeal() == appeal).count() > 3) {
            throw new CustomException("Mỗi bên được gửi tối đa 3 ảnh chứng cứ.");
        }
        images.forEach(FileValidationUtils::validateImageFile);

        var uploaded = new ArrayList<Path>();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) uploaded.forEach(LeakageEvidenceService.this::remove);
                }
            });
        }

        try {
            Files.createDirectories(evidenceDir);
            for (MultipartFile image : images) {
                String contentType = image.getContentType() == null ? "image/jpeg" : image.getContentType().toLowerCase();
                String format = switch (contentType) {
                    case "image/png" -> "png";
                    case "image/webp" -> "webp";
                    case "image/gif" -> "gif";
                    default -> "jpg";
                };
                String fileName = UUID.randomUUID() + "." + format;
                Path target = evidenceDir.resolve(fileName).normalize();
                if (!target.startsWith(evidenceDir)) {
                    throw new IllegalStateException("Invalid storage path");
                }
                Files.write(target, image.getBytes());
                uploaded.add(target);
                refs.add(new Reference(fileName, format, appeal));
            }
        } catch (Exception e) {
            uploaded.forEach(this::remove);
            throw new CustomException("Không tải được ảnh chứng cứ. Vui lòng thử lại.", 502);
        }
        return json.writeValueAsString(refs);
    }

    private void remove(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (Exception e) {
            log.warn("Could not remove rolled-back evidence {}", target.getFileName());
        }
    }

    List<SignedImage> sign(String stored) {
        Instant expiresAt = Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(15, ChronoUnit.MINUTES);
        return references(stored).stream()
                .map(ref -> new SignedImage("/uploads/evidence/" + ref.fileName(), ref.appeal(), expiresAt))
                .toList();
    }
}
